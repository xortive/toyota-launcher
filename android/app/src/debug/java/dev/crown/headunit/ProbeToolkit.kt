package dev.crown.headunit

import android.os.IBinder
import dev.crown.headunit.toolkit.BinderToolkitModule
import dev.crown.headunit.toolkit.FytToolkit
import dev.crown.headunit.toolkit.ToolkitCallbackBinder
import dev.crown.headunit.toolkit.ToolkitModule
import dev.crown.headunit.toolkit.ToolkitPort
import dev.crown.headunit.toolkit.ToolkitService
import dev.crown.headunit.toolkit.ToolkitState
import dev.crown.headunit.toolkit.ToolkitValue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A private [FytToolkit] whose every module is [module], framed with the real Parcel encoding. It never touches
 * `com.syu.ms`. The first bind connects at once; later binds connect only when [reconnect] is true.
 */
class ProbeToolkit(private val module: IBinder, private val reconnect: Boolean = false) {
    /** The callback Binder handed to each module fetch, oldest first. */
    val callbacks = CopyOnWriteArrayList<IBinder>()
    @Volatile private var events: ToolkitPort.Events? = null
    @Volatile private var binds = 0
    private val service = object : ToolkitService {
        override fun module(id: Int, sink: (Int, ToolkitValue) -> Unit): ToolkitModule =
            BinderToolkitModule(module, ToolkitCallbackBinder(sink).also { callbacks.add(it) })
        override fun watchDeath(died: () -> Unit) {}
        override fun unwatchDeath() {}
    }
    val toolkit = FytToolkit.create(object : ToolkitPort {
        override fun bind(events: ToolkitPort.Events): Boolean {
            this@ProbeToolkit.events = events
            if (binds++ == 0 || reconnect) events.connected(service)
            return true
        }
        override fun unbind() {}
    }, "CrownProbeToolkit")

    /** Reports a lost connection and waits until the toolkit has retired it. */
    fun lose() {
        val retired = CountDownLatch(1)
        toolkit.observe({ it.run() }) { if (it is ToolkitState.Retrying) retired.countDown() }
        checkNotNull(events).lost("Probe connection loss")
        check(retired.await(4, TimeUnit.SECONDS)) { "Toolkit did not retire the connection" }
    }

    /** Runs [task] on module [id]'s lane and waits until it has started. */
    fun holdLane(id: Int, task: () -> Unit) {
        val entered = CountDownLatch(1)
        toolkit.runInLane(id) { entered.countDown(); task() }
        check(entered.await(30, TimeUnit.SECONDS)) { "Module lane did not start" }
    }

    /** Waits until module [id]'s lane has finished everything queued so far. */
    fun drainLane(id: Int) {
        val done = CountDownLatch(1)
        toolkit.runInLane(id) { done.countDown() }
        check(done.await(30, TimeUnit.SECONDS)) { "Module lane did not drain" }
    }

    fun close() = toolkit.shutdown()
}
