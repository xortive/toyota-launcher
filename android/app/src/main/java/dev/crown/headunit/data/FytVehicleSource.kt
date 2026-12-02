package dev.crown.headunit.data

import android.content.*
import android.os.*
import android.util.Log
import dev.crown.headunit.model.*
import java.util.concurrent.Executors

/** Recovered FYT wire contract. Control writes originate from explicit UI actions; startup queries only request reports. */
class FytVehicleSource(
    private val context: Context,
    private val changed: (VehicleState) -> Unit,
    private val status: (String) -> Unit,
    private val raw: (Int, IntArray?) -> Unit,
    private val initialized: () -> Unit = {},
    /** Toolkit link state: true once CAN module 7 is bound, false on each disconnect, bind failure or service death. */
    private val linked: (Boolean) -> Unit = {}
) : VehicleSource {
    override val writable get() = running && module != null && FytCommands.supportsStandard(state.profileId)
    val airflowWritable get() = running && module != null && (FytCommands.supportsDirectAirflow(state.profileId) || FytCommands.supportsStandard(state.profileId))
    private val fanSelection = FanSelection()
    private val airflowSelection = AirflowSelection()
    private val airflowTimeout = Runnable {
        cancelAirflow()
        status("Mode adjustment stopped: no confirmed feedback")
    }
    // The three outlet flags arrive separately; wait for the complete feedback burst.
    private val airflowFeedback = Runnable {
        if (airflowOwner === this) {
            if (airflowSelection.feedback(state.airflow)) sendAirflowKey()
            else if (airflowSelection.target == null) cancelAirflow()
        }
    }
    private fun publish() {
        val target = airflowOwner?.airflowSelection?.target
        changed(state.withAirflowRequest(target))
    }
    private fun cancelAirflow() {
        airflowSelection.cancel()
        main.removeCallbacks(airflowTimeout); main.removeCallbacks(airflowFeedback)
        if (airflowOwner === this) {
            airflowOwner = null
            sources.toList().forEach { it.publish() }
        }
    }
    private fun sendAirflowKey() {
        send(FytCommands.key(36))
        main.removeCallbacks(airflowTimeout); main.postDelayed(airflowTimeout, 2000)
    }
    private val fanTimeout = Runnable { fanSelection.cancel(); status("Fan adjustment stopped: no confirmed feedback") }
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var running = false
    private var bound = false
    @Volatile private var generation = 0
    @Volatile private var state = VehicleState()
    private val feedback = FytFeedback()
    // Latest non-empty zone temperature callbacks (27/28), kept so a unit or side change can re-decode them.
    private val rawZones = mutableMapOf<Int, IntArray>()
    private val settingsChanged: () -> Unit = {
        loadSettings()
        if (running) { state = feedback.zones(state, rawZones); publish() }
    }
    private fun loadSettings() {
        feedback.unit = FytCallbackSettings.unit(context)
        feedback.reverseSides = FytCallbackSettings.reverseSides(context)
    }
    private fun decode(code: Int, values: IntArray?) {
        if ((code == 27 || code == 28) && values != null && values.isNotEmpty()) rawZones[code] = values
        state = feedback.apply(state, code, values)
    }
    @Volatile private var module: IBinder? = null
    private var toolkit: IBinder? = null
    private var ambientModule: IBinder? = null
    private val subscribed = mutableSetOf<Int>()
    private val reconnect = Runnable { if (running) bind() }
    private var startupReadAttempts = 0
    private val startupRead = object : Runnable {
        override fun run() {
            if (!running || module == null ||
                (state.passenger != Temperature.Unknown && state.driver != Temperature.Unknown)) return
            requestClimateReport()
            if (++startupReadAttempts < 4) main.postDelayed(this, 2000)
        }
    }
    private fun trace(message: String) {
        if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) Log.d("CrownFyt", message)
    }
    private val death = IBinder.DeathRecipient { main.post { disconnected("FYT service restarted") } }
    private val callback = object : Binder() {
        init { attachInterface(null, CALLBACK_DESCRIPTOR) }
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) { reply?.writeString(CALLBACK_DESCRIPTOR); return true }
            if (code != 1) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(CALLBACK_DESCRIPTOR)
            val updateCode = data.readInt()
            val ints = data.createIntArray()
            data.createFloatArray()
            data.createStringArray()
            val epoch = generation
            main.post {
                if (running && epoch == generation && module != null) {
                    raw(updateCode, ints)
                    trace("Feedback $updateCode: ${ints?.joinToString() ?: "no value"}")
                    decode(updateCode, ints)
                    received(updateCode)
                }
            }
            return true
        }
    }
    // Outside temperature belongs to system module 0, not CAN module 7 field 40.
    private val ambientCallback = object : Binder() {
        init { attachInterface(null, CALLBACK_DESCRIPTOR) }
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) { reply?.writeString(CALLBACK_DESCRIPTOR); return true }
            if (code != 1) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(CALLBACK_DESCRIPTOR)
            val field = data.readInt(); val values = data.createIntArray()
            data.createFloatArray(); data.createStringArray()
            val epoch = generation
            main.post {
                if (running && epoch == generation && ambientModule != null && field == 40) {
                    trace("Ambient 0/40: ${values?.joinToString() ?: "no value"}")
                    state = state.copy(outsideCelsius = AmbientTemperature.celsius(values?.firstOrNull()))
                    publish()
                }
            }
            return true
        }
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (!running) return
            toolkit = service
            val epoch = generation
            status("Connecting to FYT CAN module…")
            worker.execute {
                try {
                    service.linkToDeath(death, 0)
                    val system = parcelCall(service, TOOLKIT_DESCRIPTOR, 1, { writeInt(0) }) { readStrongBinder() }
                    val can = parcelCall(service, TOOLKIT_DESCRIPTOR, 1, { writeInt(7) }) { readStrongBinder() }
                        ?: error("CAN module 7 unavailable")
                    main.post {
                        if (!running || epoch != generation) return@post
                        module = can
                        ambientModule = system
                        status("FYT connected · waiting for profile")
                        linked(true)
                        worker.execute {
                            try {
                                system?.let { subscribe(it, 40, true, ambientCallback) }
                                for (code in FytFeedback.codes) {
                                    if (!running || epoch != generation) break
                                    subscribe(can, code, true)
                                    synchronized(subscribed) { subscribed.add(code) }
                                    // Register requests initial feedback. get also covers builds which omit it.
                                    val initial = parcelCall(can, MODULE_DESCRIPTOR, 2, {
                                        writeInt(code); writeIntArray(null); writeFloatArray(null); writeStringArray(null)
                                    }) {
                                        if (readInt() == 0) null else {
                                            val value = createIntArray(); createFloatArray(); createStringArray(); value
                                        }
                                    }
                                    main.post {
                                        if (running && epoch == generation && module === can) {
                                            raw(code, initial)
                                            trace("Initial $code: ${initial?.joinToString() ?: "no value"}")
                                            decode(code, initial)
                                            received(code)
                                        }
                                    }
                                }
                                main.post {
                                    if (running && epoch == generation && module === can) {
                                        initialized()
                                        requestClimateReport()
                                        startupReadAttempts = 0
                                        main.removeCallbacks(startupRead)
                                        main.postDelayed(startupRead, 2000)
                                    }
                                }
                            } catch (e: Exception) { main.post { if (epoch == generation) disconnected("FYT read failed: ${e.message}") } }
                        }
                    }
                } catch (e: Exception) { main.post { if (epoch == generation) disconnected("FYT unavailable: ${e.message}") } }
            }
        }
        override fun onServiceDisconnected(name: ComponentName) { disconnected("FYT disconnected") }
        override fun onBindingDied(name: ComponentName) { disconnected("FYT binding died") }
        override fun onNullBinding(name: ComponentName) { disconnected("FYT returned no interface") }
    }
    override fun start() {
        if (running) return
        running = true
        sources.add(this)
        loadSettings(); FytCallbackSettings.observe(settingsChanged)
        state = VehicleState(); rawZones.clear()
        changed(state)
        bind()
    }
    override fun stop() {
        cancelAirflow()
        sources.remove(this)
        FytCallbackSettings.unobserve(settingsChanged)
        running = false
        generation++
        fanSelection.cancel()
        main.removeCallbacks(fanTimeout)
        main.removeCallbacks(reconnect)
        main.removeCallbacks(startupRead)
        release()
    }
    fun close() { stop(); worker.shutdown() }
    /** Installed FYT CAN dispatcher command 1009 controls only its climate popup setting. */
    fun setStockClimatePopupEnabled(enabled: Boolean) {
        send(FytCommand(1009, intArrayOf(if (enabled) 1 else 0)))
    }
    override fun act(action: VehicleAction) {
        if (action is VehicleAction.SelectAirflow && FytCommands.supportsStandard(state.profileId)) {
            if (!writable || airflowOwner != null) return
            if (airflowSelection.start(state.airflow, action.mode)) {
                airflowOwner = this
                sources.toList().forEach { it.publish() }
                sendAirflowKey()
            }
            return
        }
        if(action is VehicleAction.SelectFan) {
            if(!writable) return
            val key=fanSelection.start(state.fan,action.level) ?: return
            sendFanKey(key)
            return
        }
        val command=FytCommands.action(state,action,feedback.reverseSides) ?: run {
            status("Command unavailable for profile ${state.profileId ?: "unknown"}")
            return
        }
        send(command)
    }
    private fun requestClimateReport() {
        if (!FytCommands.supportsStandard(state.profileId)) return
        // Installed IS300 command 3 -> box 0x90 [0x28,0]. Verified read-only
        // snapshot: power/A/C, fan/outlets, zone temperatures and ambient.
        val now = SystemClock.elapsedRealtime()
        if (now - lastClimateQuery < 1000) return
        lastClimateQuery = now
        send(FytCommand(3, intArrayOf(0x28, 0)))
    }
    private fun received(code: Int) {
        if(code==1000) {
            status(when {
                writable -> "FYT connected · IS300 controls"
                airflowWritable -> "FYT connected · Alphard airflow route"
                else -> "FYT connected · unmapped profile ${state.profileId ?: "—"}"
            })
            fanSelection.cancel(); main.removeCallbacks(fanTimeout)
            cancelAirflow()
            requestClimateReport()
        }
        if (code in 18..20 && airflowOwner === this) {
            main.removeCallbacks(airflowFeedback); main.postDelayed(airflowFeedback, 100)
        }
        if (code == 10 && state.power == false) cancelAirflow()
        publish()
        if(code==21 && fanSelection.target!=null) {
            val next=fanSelection.feedback(state.fan)
            if(next!=null) sendFanKey(next)
            else if(fanSelection.target==null) main.removeCallbacks(fanTimeout)
        }
    }
    private fun sendFanKey(key: Int) {
        send(FytCommands.key(key))
        main.removeCallbacks(fanTimeout); main.postDelayed(fanTimeout,2000)
    }
    private fun send(command: FytCommand) {
        val binder=module ?: return
        val epoch=generation
        val profile=state.profileId
        worker.execute {
            if(!running || epoch!=generation || state.profileId!=profile) return@execute
            try {
                writeCommand(binder,command.command,command.values)
                command.release?.let { release ->
                    try { Thread.sleep(100) } finally { writeCommand(binder,command.command,release) }
                }
            } catch(e: Exception) {
                main.post { if(epoch==generation) { fanSelection.cancel(); main.removeCallbacks(fanTimeout); cancelAirflow(); status("FYT command failed: ${e.message}") } }
            }
        }
    }
    private fun writeCommand(binder: IBinder, command: Int, values: IntArray) {
        trace("Command $command: ${values.joinToString()}")
        val data=Parcel.obtain()
        try {
            data.writeInterfaceToken(MODULE_DESCRIPTOR); data.writeInt(command)
            data.writeIntArray(values); data.writeFloatArray(null); data.writeStringArray(null)
            check(binder.transact(1,data,null,IBinder.FLAG_ONEWAY)) { "Command transaction rejected" }
        } finally { data.recycle() }
    }
    private fun bind() {
        if (!running || bound) return
        status("Binding to FYT…")
        try {
            bound = context.bindService(Intent("com.syu.ms.toolkit").setComponent(ComponentName("com.syu.ms", "app.ToolkitService")), connection, Context.BIND_AUTO_CREATE)
            if (!bound) disconnected("FYT service not installed or not exported")
        } catch (e: Exception) { disconnected("FYT binding rejected: ${e.message}") }
    }
    private fun disconnected(message: String) {
        if (!running) return
        generation++
        main.removeCallbacks(startupRead)
        cancelAirflow()
        fanSelection.cancel(); main.removeCallbacks(fanTimeout)
        release()
        state = VehicleState(); rawZones.clear()
        linked(false)
        changed(state)
        status(message)
        main.removeCallbacks(reconnect)
        main.postDelayed(reconnect, 5000)
    }
    private fun release() {
        val oldAmbient = ambientModule
        ambientModule = null
        if (oldAmbient != null) worker.execute { runCatching { subscribe(oldAmbient, 40, false, ambientCallback) } }
        val oldModule = module
        module = null
        val oldCodes = FytFeedback.codes.toList()
        synchronized(subscribed) { subscribed.clear() }
        if (oldModule != null) worker.execute { for (code in oldCodes) runCatching { subscribe(oldModule, code, false) } }
        toolkit?.let { runCatching { it.unlinkToDeath(death, 0) } }
        toolkit = null
        if (bound) { runCatching { context.unbindService(connection) }; bound = false }
    }
    private fun subscribe(binder: IBinder, code: Int, register: Boolean, listener: IBinder = callback) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(MODULE_DESCRIPTOR)
            data.writeStrongBinder(listener)
            data.writeInt(code)
            if (register) data.writeInt(1)
            check(binder.transact(if (register) 3 else 4, data, null, IBinder.FLAG_ONEWAY)) { "Callback transaction rejected" }
        } finally { data.recycle() }
    }
    private fun <T> parcelCall(binder: IBinder, descriptor: String, code: Int, write: Parcel.() -> Unit, read: Parcel.() -> T): T {
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(descriptor); data.write()
            check(binder.transact(code, data, reply, 0)) { "Binder transaction rejected" }
            reply.readException()
            return reply.read()
        } finally { reply.recycle(); data.recycle() }
    }
    companion object {
        // Activity and overlay subscribe independently but share the same pending visual mode.
        private val sources = mutableSetOf<FytVehicleSource>()
        private var airflowOwner: FytVehicleSource? = null
        private var lastClimateQuery = -1000L
        const val TOOLKIT_DESCRIPTOR = "com.syu.ipc.IRemoteToolkit"
        const val MODULE_DESCRIPTOR = "com.syu.ipc.IRemoteModule"
        const val CALLBACK_DESCRIPTOR = "com.syu.ipc.IModuleCallback"
    }
}
