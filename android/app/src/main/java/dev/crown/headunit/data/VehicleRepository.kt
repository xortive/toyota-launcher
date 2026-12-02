package dev.crown.headunit.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.crown.headunit.media.FytModule
import dev.crown.headunit.model.*
import dev.crown.headunit.toolkit.FytToolkit
import dev.crown.headunit.toolkit.ToolkitState
import dev.crown.headunit.toolkit.mainThreadExecutor

/** CAN module 7 link: [DOWN] until it is ready, [LINKED] once ready, [SETTLED] once its initial feedback has been delivered. */
enum class VehicleLink { DOWN, LINKED, SETTLED }

interface VehicleObserver {
    fun changed(state: VehicleState)
    /** Delivered when observing starts and on every change. Only a real disconnect reports [VehicleLink.DOWN]. */
    fun link(link: VehicleLink) {}
    /** [VehicleRepository.status] or [VehicleRepository.rawLog] changed. */
    fun diagnostics() {}
}

/**
 * The process-wide climate and amplifier feed: CAN module 7 feedback decoded with [FytFeedback] and
 * [FytCallbackSettings], plus outside temperature from system module 0 code 40. Connecting only requests reports;
 * every write follows an explicit UI action. Main thread only.
 */
class VehicleRepository private constructor(private val context: Context, toolkit: FytToolkit) {
    private val main = Handler(Looper.getMainLooper())
    private val observers = mutableListOf<VehicleObserver>()
    // Read on the CAN lane by command guards.
    @Volatile private var decoded = VehicleState()
    /** Decoded feedback plus the airflow mode a running MODE sequence is heading for. */
    val state: VehicleState get() = decoded.withAirflowRequest(airflowSelection.target)
    var link = VehicleLink.DOWN; private set
    var status = "Binding to FYT…"; private set
    private val log = ArrayDeque<String>()
    val rawLog: List<String> get() = log.toList()
    /** The stock climate popup setting last reported by callback 1001, or null before the first report. */
    var stockPopupEnabled: Boolean? = null; private set
    val writable get() = link != VehicleLink.DOWN && FytCommands.supportsStandard(decoded.profileId)
    val airflowWritable get() = link != VehicleLink.DOWN &&
        (FytCommands.supportsDirectAirflow(decoded.profileId) || FytCommands.supportsStandard(decoded.profileId))
    /** Bumped on every CAN link change so a settle barrier from an earlier link is ignored. */
    private var session = 0
    private val feedback = FytFeedback()
    // Latest non-empty zone temperature callbacks (27/28), kept so a unit or side change can re-decode them.
    private val rawZones = mutableMapOf<Int, IntArray>()
    private val fanSelection = FanSelection()
    private val airflowSelection = AirflowSelection()
    private var lastClimateQuery = -1000L
    private var startupReadAttempts = 0
    private val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val airflowTimeout = Runnable {
        cancelAirflow()
        setStatus("Mode adjustment stopped: no confirmed feedback")
    }
    // The three outlet flags arrive separately; wait for the complete feedback burst.
    private val airflowFeedback = Runnable {
        if (airflowSelection.target != null) {
            if (airflowSelection.feedback(decoded.airflow)) sendAirflowKey()
            else if (airflowSelection.target == null) cancelAirflow()
        }
    }
    private val fanTimeout = Runnable { fanSelection.cancel(); setStatus("Fan adjustment stopped: no confirmed feedback") }
    private val startupRead = object : Runnable {
        override fun run() {
            if (link == VehicleLink.DOWN ||
                (decoded.passenger != Temperature.Unknown && decoded.driver != Temperature.Unknown)) return
            requestClimateReport()
            if (++startupReadAttempts < 4) main.postDelayed(this, 2000)
        }
    }
    private val can = FytModule(context, 7, FytFeedback.codes.toList(), { code, ints, _ -> received(code, ints) }, ::canLinked, toolkit)
    // Outside temperature comes from system module 0 code 40; CAN module 7 field 40 is unrelated.
    private val system = FytModule(context, 0, listOf(40), { _, ints, _ ->
        trace("Ambient 0/40: ${ints?.joinToString() ?: "no value"}")
        decoded = decoded.copy(outsideCelsius = AmbientTemperature.celsius(ints?.firstOrNull()))
        publish()
    }, {}, toolkit)

    init {
        loadSettings()
        FytCallbackSettings.observe {
            loadSettings()
            decoded = feedback.zones(decoded, rawZones); publish()
        }
        toolkit.observe(mainThreadExecutor, ::toolkitChanged)
        system.start(); can.start()
    }

    /** [observer] receives the current link and state at once. */
    fun observe(observer: VehicleObserver) {
        if (observer in observers) return
        observers += observer
        observer.link(link)
        observer.changed(state)
    }
    fun unobserve(observer: VehicleObserver) { observers.remove(observer) }

    /** Installed FYT CAN dispatcher command 1009 controls only its climate popup setting. */
    fun setStockClimatePopupEnabled(enabled: Boolean) = send(FytCommand(1009, intArrayOf(if (enabled) 1 else 0)))

    fun act(action: VehicleAction) {
        if (action is VehicleAction.SelectAirflow && FytCommands.supportsStandard(decoded.profileId)) {
            if (!writable || airflowSelection.target != null) return
            if (airflowSelection.start(decoded.airflow, action.mode)) {
                publish()
                sendAirflowKey()
            }
            return
        }
        if (action is VehicleAction.SelectFan) {
            if (!writable) return
            val key = fanSelection.start(decoded.fan, action.level) ?: return
            sendFanKey(key)
            return
        }
        val command = FytCommands.action(decoded, action, feedback.reverseSides) ?: run {
            setStatus("Command unavailable for profile ${decoded.profileId ?: "unknown"}")
            return
        }
        send(command)
    }

    private fun toolkitChanged(next: ToolkitState) {
        when (next) {
            ToolkitState.Binding -> if (link == VehicleLink.DOWN) setStatus("Binding to FYT…")
            ToolkitState.Connected -> if (link == VehicleLink.DOWN) setStatus("Connecting to FYT CAN module…")
            is ToolkitState.Retrying -> setStatus(next.reason)
            ToolkitState.Idle -> Unit
        }
    }

    private fun canLinked(up: Boolean) {
        session++
        if (up) {
            setStatus("FYT connected · waiting for profile")
            setLink(VehicleLink.LINKED)
            val current = session
            can.afterQueued { if (session == current) settled() }
            return
        }
        main.removeCallbacks(startupRead)
        cancelAirflow()
        fanSelection.cancel(); main.removeCallbacks(fanTimeout)
        decoded = VehicleState(); rawZones.clear()
        setLink(VehicleLink.DOWN)
        publish()
    }

    private fun settled() {
        setLink(VehicleLink.SETTLED)
        requestClimateReport()
        startupReadAttempts = 0
        main.removeCallbacks(startupRead)
        main.postDelayed(startupRead, 2000)
    }

    private fun received(code: Int, values: IntArray?) {
        log.addFirst("$code: ${values?.joinToString() ?: "no value"}")
        while (log.size > 40) log.removeLast()
        trace("Feedback $code: ${values?.joinToString() ?: "no value"}")
        observers.toList().forEach { it.diagnostics() }
        if ((code == 27 || code == 28) && values != null && values.isNotEmpty()) rawZones[code] = values
        if (code == 1001) values?.firstOrNull()?.takeIf { it in 0..1 }?.let { stockPopupEnabled = it == 1 }
        decoded = feedback.apply(decoded, code, values)
        if (code == 1000) {
            setStatus(when {
                writable -> "FYT connected · IS300 controls"
                airflowWritable -> "FYT connected · Alphard airflow route"
                else -> "FYT connected · unmapped profile ${decoded.profileId ?: "—"}"
            })
            fanSelection.cancel(); main.removeCallbacks(fanTimeout)
            cancelAirflow()
            requestClimateReport()
        }
        if (code in 18..20 && airflowSelection.target != null) {
            main.removeCallbacks(airflowFeedback); main.postDelayed(airflowFeedback, 100)
        }
        if (code == 10 && decoded.power == false) cancelAirflow()
        publish()
        if (code == 21 && fanSelection.target != null) {
            val next = fanSelection.feedback(decoded.fan)
            if (next != null) sendFanKey(next)
            else if (fanSelection.target == null) main.removeCallbacks(fanTimeout)
        }
    }

    private fun requestClimateReport() {
        if (!FytCommands.supportsStandard(decoded.profileId)) return
        // Installed IS300 command 3 -> box 0x90 [0x28,0]. Verified read-only
        // snapshot: power/A/C, fan/outlets, zone temperatures and ambient.
        val now = SystemClock.elapsedRealtime()
        if (now - lastClimateQuery < 1000) return
        lastClimateQuery = now
        send(FytCommand(3, intArrayOf(0x28, 0)))
    }

    private fun cancelAirflow() {
        val running = airflowSelection.target != null
        airflowSelection.cancel()
        main.removeCallbacks(airflowTimeout); main.removeCallbacks(airflowFeedback)
        if (running) publish()
    }

    private fun sendAirflowKey() {
        send(FytCommands.key(36))
        main.removeCallbacks(airflowTimeout); main.postDelayed(airflowTimeout, 2000)
    }

    private fun sendFanKey(key: Int) {
        send(FytCommands.key(key))
        main.removeCallbacks(fanTimeout); main.postDelayed(fanTimeout, 2000)
    }

    /** Skipped when the profile changes before the CAN lane reaches it. */
    private fun send(command: FytCommand) {
        val profile = decoded.profileId
        trace("Command ${command.command}: ${command.values.joinToString()}${command.release?.let { " then ${it.joinToString()}" } ?: ""}")
        can.send(command.command, command.values, allowed = { decoded.profileId == profile }, release = command.release, failed = { e ->
            fanSelection.cancel(); main.removeCallbacks(fanTimeout); cancelAirflow()
            setStatus("FYT command failed: ${e.message}")
        })
    }

    private fun loadSettings() {
        feedback.unit = FytCallbackSettings.unit(context)
        feedback.reverseSides = FytCallbackSettings.reverseSides(context)
    }

    private fun publish() { val next = state; observers.toList().forEach { it.changed(next) } }
    private fun setLink(next: VehicleLink) {
        if (link == next) return
        link = next
        observers.toList().forEach { it.link(next) }
    }
    private fun setStatus(message: String) { status = message; observers.toList().forEach { it.diagnostics() } }
    private fun trace(message: String) { if (debuggable) Log.d("CrownFyt", message) }

    companion object {
        private var instance: VehicleRepository? = null
        /** Main thread only. */
        fun get(context: Context) = instance ?: VehicleRepository(context.applicationContext, FytToolkit.get(context)).also { instance = it }
    }
}

/** A screen's view of [VehicleRepository]: [start] and [stop] only attach and detach an observer. */
class LiveVehicleSource(private val vehicle: VehicleRepository, onChanged: (VehicleState) -> Unit, onDiagnostics: () -> Unit) : VehicleSource {
    private val observer = object : VehicleObserver {
        override fun changed(state: VehicleState) = onChanged(state)
        override fun diagnostics() = onDiagnostics()
    }
    override val writable get() = vehicle.writable
    override val airflowWritable get() = vehicle.airflowWritable
    override val status get() = vehicle.status
    override val rawLog get() = vehicle.rawLog
    override fun start() = vehicle.observe(observer)
    override fun stop() = vehicle.unobserve(observer)
    override fun act(action: VehicleAction) = vehicle.act(action)
}
