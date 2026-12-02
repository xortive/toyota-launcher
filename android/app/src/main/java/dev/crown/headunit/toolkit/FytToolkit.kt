package dev.crown.headunit.toolkit

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min

/** One Toolkit report: the int and string arrays of a module callback or `get` reply. */
class ToolkitValue(val ints: IntArray?, val strings: Array<String>?)

/** The Toolkit binder died or refused a transaction outright; the whole connection is rebuilt. */
class ToolkitGone(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Binding to FYT's `com.syu.ms` Toolkit service. Events may arrive on any thread. */
interface ToolkitPort {
    interface Events {
        fun connected(service: ToolkitService)
        fun lost(reason: String)
    }
    /** Starts one bind attempt. Returns false when the service is missing or refuses the bind. */
    fun bind(events: Events): Boolean
    fun unbind()
}

/** A connected Toolkit service. Every call blocks and may throw [ToolkitGone]. */
interface ToolkitService {
    /** Returns module [id], or null when the service has none. [sink] receives that module's callbacks on a Binder thread. */
    fun module(id: Int, sink: (Int, ToolkitValue) -> Unit): ToolkitModule?
    fun watchDeath(died: () -> Unit)
    fun unwatchDeath()
}

/** One Toolkit module with its callback Binder. Every call blocks and may throw [ToolkitGone]. */
interface ToolkitModule {
    /** [initial] asks the service to answer with the current value through the callback. */
    fun register(code: Int, initial: Boolean)
    fun unregister(code: Int)
    fun get(code: Int): ToolkitValue?
    fun send(command: Int, ints: IntArray?, strings: Array<String>?)
}

/** The single thread that owns all connection state. */
interface ToolkitLoop : Executor {
    fun schedule(delayMillis: Long, task: Runnable)
    fun cancel(task: Runnable)
    fun quit()
}

sealed class ToolkitState {
    /** No module is in use, so the service is not bound. */
    data object Idle : ToolkitState()
    data object Binding : ToolkitState()
    /** The service is bound; modules become ready one by one. */
    data object Connected : ToolkitState()
    data class Retrying(val reason: String, val delayMillis: Long) : ToolkitState()
}

/**
 * The process-wide connection to FYT's Toolkit service, shared by every module user.
 *
 * All connection state lives on [loop]. Module binders are fetched once per connection attempt. Each module
 * has one callback Binder and a registry of clients by code: the remote register is sent when the first client
 * wants a code and the unregister when the last one leaves. The last value of every code is cached, so a later
 * client receives it at once without a Binder read. Event codes (a hardware key, the stock volume popup) are
 * never read, cached or replayed. Blocking reads and commands run on one lane per module, so a slow CAN read
 * cannot stall the DSP. Commands are never replayed after a reconnect.
 */
class FytToolkit(
    private val port: ToolkitPort,
    private val loop: ToolkitLoop,
    private val lanes: (Int) -> Executor,
    private val log: (String) -> Unit = {},
) {
    /** One user of one module. Callbacks run on [callbacks]. */
    class Client internal constructor(
        val module: Int,
        val codes: Set<Int>,
        internal val callbacks: Executor,
        internal val update: (Int, IntArray?, Array<String>?) -> Unit,
        internal val connection: (Boolean) -> Unit,
    ) {
        @Volatile internal var open = true
        /** Loop only: whether connection(true) was the last link state delivered. */
        internal var told = false
    }

    private class Live(val attempt: Int, val module: ToolkitModule)

    private inner class Slot(val id: Int) {
        val lane = lanes(id)
        val clients = mutableListOf<Client>()
        /** Number of clients per subscribed code. */
        val counts = mutableMapOf<Int, Int>()
        val cache = mutableMapOf<Int, ToolkitValue>()
        var acquiring = false
        var missing = 0
        @Volatile var live: Live? = null
        val retry = Runnable { acquire(this) }
    }

    private val slots = ConcurrentHashMap<Int, Slot>()
    private fun slot(id: Int) = slots.computeIfAbsent(id) { Slot(it) }

    @Volatile private var attempt = 0
    private var bound = false
    private var service: ToolkitService? = null
    private var failures = 0
    @Volatile var state: ToolkitState = ToolkitState.Idle
        private set
    private val watchers = mutableListOf<Pair<Executor, (ToolkitState) -> Unit>>()
    private val rebind = Runnable { if (wanted() && !bound) bind() }

    fun open(module: Int, codes: Collection<Int>, callbacks: Executor,
             update: (Int, IntArray?, Array<String>?) -> Unit, connection: (Boolean) -> Unit): Client {
        val client = Client(module, codes.toSet(), callbacks, update, connection)
        loop.execute { attach(client) }
        return client
    }

    /** Commands already queued for [client] still run; nothing more is delivered to it. */
    fun close(client: Client) {
        client.open = false
        loop.execute { detach(client) }
    }

    /**
     * Queues a command on the module lane. Dropped when the module is not ready; skipped when the connection
     * changed or [allowed] (evaluated on the lane) is false. [release] is written 100 ms later, as a key release.
     */
    fun send(client: Client, command: Int, ints: IntArray?, strings: Array<String>?, release: IntArray? = null,
             allowed: () -> Boolean = { true }, failed: (Exception) -> Unit = {}) {
        if (!client.open) return
        val slot = slot(client.module)
        val live = slot.live ?: return
        slot.lane.execute {
            if (slot.live !== live || !allowed()) return@execute
            try {
                live.module.send(command, ints, strings)
                if (release != null) try { Thread.sleep(KEY_RELEASE_MILLIS) } finally { live.module.send(command, release, null) }
            } catch (e: Exception) {
                loop.execute { failure(live.attempt, e, "FYT command failed") }
                client.callbacks.execute { if (client.open) failed(e) }
            }
        }
    }

    /** Reads [codes] again after an observed hardware or profile change and delivers them to every client of each code. */
    fun refresh(client: Client, codes: Collection<Int>) {
        if (!client.open) return
        val slot = slot(client.module)
        val live = slot.live ?: return
        val keys = codes.distinct().filter { it in client.codes && !isEvent(slot.id, it) }
        slot.lane.execute {
            for (code in keys) {
                if (slot.live !== live) return@execute
                try {
                    live.module.get(code)?.let { value -> loop.execute { deliver(slot, live, code, value) } }
                } catch (e: Exception) {
                    loop.execute { failure(live.attempt, e, "FYT read failed") }
                    return@execute
                }
            }
        }
    }

    /** Runs [block] for [client] once every read and command queued on its module so far has finished and been delivered. */
    fun afterQueued(client: Client, block: () -> Unit) {
        slot(client.module).lane.execute {
            loop.execute { client.callbacks.execute { if (client.open) block() } }
        }
    }

    /** Runs [task] on module [module]'s lane, after the work already queued there. Diagnostic probes use it to hold the lane. */
    fun runInLane(module: Int, task: () -> Unit) = slot(module).lane.execute(task)

    /** [watcher] receives the current state at once, then every change. */
    fun observe(callbacks: Executor, watcher: (ToolkitState) -> Unit) = loop.execute {
        watchers += callbacks to watcher
        val current = state
        callbacks.execute { watcher(current) }
    }

    /** Releases the connection and stops the loop and lanes. Only for instances that are not the process-wide one. */
    fun shutdown() = loop.execute {
        slots.values.forEach { slot -> slot.clients.toList().forEach { it.open = false; detach(it) } }
        release()
        slots.values.forEach { (it.lane as? ExecutorService)?.shutdown() }
        loop.quit()
    }

    private fun wanted() = slots.values.any { it.clients.isNotEmpty() }

    private fun attach(client: Client) {
        if (!client.open) return
        val slot = slot(client.module)
        slot.clients += client
        val live = slot.live
        val cached = mutableListOf<Pair<Int, ToolkitValue>>()
        for (code in client.codes) {
            val count = (slot.counts[code] ?: 0) + 1
            slot.counts[code] = count
            if (live == null) continue
            if (count == 1) subscribe(slot, live, code)
            else slot.cache[code]?.let { cached += code to it }
        }
        // Reads are queued before the client hears connection(true), so its afterQueued barrier follows them.
        if (live != null) {
            tell(client, true)
            cached.forEach { (code, value) -> deliverTo(client, slot, live, code, value) }
        }
        if (state == ToolkitState.Idle) bind() else if (live == null) acquire(slot)
    }

    private fun detach(client: Client) {
        val slot = slots[client.module] ?: return
        if (!slot.clients.remove(client)) return
        val live = slot.live
        for (code in client.codes) {
            val count = (slot.counts[code] ?: continue) - 1
            if (count > 0) { slot.counts[code] = count; continue }
            slot.counts.remove(code)
            slot.cache.remove(code)
            if (live != null) slot.lane.execute { runCatching { live.module.unregister(code) } }
        }
        if (!wanted()) release()
    }

    private fun bind() {
        attempt++
        val current = attempt
        bound = true
        publish(ToolkitState.Binding)
        val events = object : ToolkitPort.Events {
            override fun connected(service: ToolkitService) = loop.execute { connected(current, service) }
            override fun lost(reason: String) = loop.execute { lost(current, reason) }
        }
        val accepted = try { port.bind(events) } catch (e: Exception) { lost(current, "FYT binding rejected: ${e.message}"); return }
        if (!accepted) lost(current, "FYT service not installed or not exported")
    }

    private fun connected(current: Int, connected: ToolkitService) {
        if (current != attempt || !bound) return
        service = connected
        failures = 0
        try { connected.watchDeath { loop.execute { lost(current, "FYT service restarted") } } }
        catch (e: Exception) { lost(current, "FYT unavailable: ${e.message}"); return }
        publish(ToolkitState.Connected)
        slots.values.forEach(::acquire)
    }

    private fun lost(current: Int, reason: String) {
        if (current != attempt || !bound) return
        log("Toolkit connection lost: $reason")
        drop()
        val delay = BACKOFF_MILLIS[min(failures, BACKOFF_MILLIS.lastIndex)]
        failures++
        publish(ToolkitState.Retrying(reason, delay))
        loop.schedule(delay, rebind)
    }

    /** No client remains: unbind and forget the backoff. */
    private fun release() {
        loop.cancel(rebind)
        drop()
        failures = 0
        publish(ToolkitState.Idle)
    }

    /** Retires the current attempt: module binders, caches and the binding. */
    private fun drop() {
        attempt++
        for (slot in slots.values) {
            loop.cancel(slot.retry)
            slot.live = null
            slot.acquiring = false
            slot.missing = 0
            slot.cache.clear()
            slot.clients.forEach { tell(it, false) }
        }
        service?.let { runCatching { it.unwatchDeath() } }
        service = null
        if (bound) { bound = false; runCatching { port.unbind() } }
    }

    private fun acquire(slot: Slot) {
        val connected = service ?: return
        if (slot.acquiring || slot.live != null || slot.clients.isEmpty()) return
        slot.acquiring = true
        val current = attempt
        slot.lane.execute {
            val result = runCatching {
                connected.module(slot.id) { code, value -> loop.execute { callback(slot, current, code, value) } }
            }
            loop.execute {
                if (current != attempt) return@execute
                slot.acquiring = false
                val module = result.getOrElse { failure(current, it, "FYT unavailable"); null }
                if (module != null) ready(slot, Live(current, module))
                else if (result.isSuccess || result.exceptionOrNull() !is ToolkitGone) missing(slot)
            }
        }
    }

    /** The service lacks this module (or refused it); other modules stay connected while it is retried. */
    private fun missing(slot: Slot) {
        val delay = BACKOFF_MILLIS[min(slot.missing, BACKOFF_MILLIS.lastIndex)]
        slot.missing++
        log("Toolkit module ${slot.id} unavailable; retrying in $delay ms")
        loop.schedule(delay, slot.retry)
    }

    private fun ready(slot: Slot, live: Live) {
        slot.live = live
        slot.missing = 0
        slot.counts.keys.forEach { subscribe(slot, live, it) }
        slot.clients.forEach { tell(it, true) }
    }

    /** Registers [code] and reads its current value; the service also answers the register when the code is not an event. */
    private fun subscribe(slot: Slot, live: Live, code: Int) {
        val event = isEvent(slot.id, code)
        slot.lane.execute {
            if (slot.live !== live) return@execute
            try {
                live.module.register(code, !event)
                if (!event) live.module.get(code)?.let { value -> loop.execute { deliver(slot, live, code, value) } }
            } catch (e: Exception) {
                loop.execute { failure(live.attempt, e, "FYT read failed") }
            }
        }
    }

    private fun failure(current: Int, error: Throwable, context: String) {
        if (error is ToolkitGone) lost(current, "$context: ${error.message}")
        else log("$context: ${error.message}")
    }

    private fun callback(slot: Slot, current: Int, code: Int, value: ToolkitValue) {
        val live = slot.live ?: return
        if (live.attempt == current) deliver(slot, live, code, value)
    }

    private fun deliver(slot: Slot, live: Live, code: Int, value: ToolkitValue) {
        if (slot.live !== live || code !in slot.counts) return
        if (!isEvent(slot.id, code)) slot.cache[code] = value
        slot.clients.forEach { if (code in it.codes) deliverTo(it, slot, live, code, value) }
    }

    private fun deliverTo(client: Client, slot: Slot, live: Live, code: Int, value: ToolkitValue) {
        client.callbacks.execute { if (client.open && slot.live === live) client.update(code, value.ints, value.strings) }
    }

    private fun tell(client: Client, up: Boolean) {
        if (client.told == up) return
        client.told = up
        client.callbacks.execute { if (client.open) client.connection(up) }
    }

    private fun publish(next: ToolkitState) {
        if (state == next) return
        state = next
        watchers.forEach { (callbacks, watcher) -> callbacks.execute { watcher(next) } }
    }

    companion object {
        /**
         * Codes that report a single moment: module 0 code 133 is a hardware key press and module 4 code 25
         * says the stock volume popup is about to show. Replaying either would act on something that is over.
         */
        val EVENTS = mapOf(0 to setOf(133), 4 to setOf(25))
        fun isEvent(module: Int, code: Int) = EVENTS[module]?.contains(code) == true
        /** Delay before the first, second, and every later rebind after a lost connection. */
        val BACKOFF_MILLIS = longArrayOf(1000, 2000, 5000)
        /** Gap between a key press and its release. */
        const val KEY_RELEASE_MILLIS = 100L

        @Volatile private var instance: FytToolkit? = null
        fun get(context: Context): FytToolkit = instance ?: synchronized(this) {
            instance ?: create(AndroidToolkitPort(context.applicationContext), "FytToolkit").also { instance = it }
        }
        /** A toolkit on its own loop thread with one single-thread lane per module, named after [name]. */
        fun create(port: ToolkitPort, name: String, log: (String) -> Unit = { android.util.Log.i("CrownToolkit", it) }) =
            FytToolkit(port, HandlerToolkitLoop(name), { id -> Executors.newSingleThreadExecutor { Thread(it, "$name-$id") } }, log)
    }
}
