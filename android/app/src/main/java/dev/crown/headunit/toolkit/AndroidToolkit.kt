package dev.crown.headunit.toolkit

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.RemoteException
import java.util.concurrent.Executor

/** Interface descriptors of the recovered `com.syu.ipc` Toolkit contract. */
object ToolkitDescriptors {
    const val TOOLKIT = "com.syu.ipc.IRemoteToolkit"
    const val MODULE = "com.syu.ipc.IRemoteModule"
    const val CALLBACK = "com.syu.ipc.IModuleCallback"
}

/** Runs tasks on the main thread. */
val mainThreadExecutor: Executor by lazy { val main = Handler(Looper.getMainLooper()); Executor { main.post(it) } }

/** A [ToolkitLoop] on its own [HandlerThread]. */
class HandlerToolkitLoop(name: String) : ToolkitLoop {
    private val thread = HandlerThread(name).also { it.start() }
    private val handler = Handler(thread.looper)
    override fun execute(task: Runnable) { handler.post(task) }
    override fun schedule(delayMillis: Long, task: Runnable) { handler.postDelayed(task, delayMillis) }
    override fun cancel(task: Runnable) = handler.removeCallbacks(task)
    override fun quit() { thread.quitSafely() }
}

/** Binds `com.syu.ms/app.ToolkitService`. Only the [FytToolkit] loop calls [bind] and [unbind]. */
class AndroidToolkitPort(private val context: Context) : ToolkitPort {
    private var connection: ServiceConnection? = null
    override fun bind(events: ToolkitPort.Events): Boolean {
        val next = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) = events.connected(BinderToolkitService(service))
            override fun onServiceDisconnected(name: ComponentName) = events.lost("FYT disconnected")
            override fun onBindingDied(name: ComponentName) = events.lost("FYT binding died")
            override fun onNullBinding(name: ComponentName) = events.lost("FYT returned no interface")
        }
        // Android expects unbindService even when bindService returns false.
        connection = next
        return context.bindService(Intent("com.syu.ms.toolkit").setComponent(ComponentName("com.syu.ms", "app.ToolkitService")),
            next, Context.BIND_AUTO_CREATE)
    }
    override fun unbind() {
        connection?.let { runCatching { context.unbindService(it) } }
        connection = null
    }
}

/** The Toolkit service Binder: transaction 1 returns the module Binder for a module id. */
class BinderToolkitService(private val toolkit: IBinder) : ToolkitService {
    private var death: IBinder.DeathRecipient? = null
    override fun module(id: Int, sink: (Int, ToolkitValue) -> Unit): ToolkitModule? =
        call(toolkit, ToolkitDescriptors.TOOLKIT, 1, { writeInt(id) }) { readStrongBinder() }
            ?.let { BinderToolkitModule(it, ToolkitCallbackBinder(sink)) }
    override fun watchDeath(died: () -> Unit) {
        val recipient = IBinder.DeathRecipient { died() }
        gone { toolkit.linkToDeath(recipient, 0) }
        death = recipient
    }
    override fun unwatchDeath() { death?.let { runCatching { toolkit.unlinkToDeath(it, 0) } }; death = null }
}

/**
 * One module Binder. Transaction 1 is a one-way command, 2 a blocking `get`, 3 and 4 register and unregister
 * [callback] for a code. Each Parcel carries a code, an int array, a float array (always null here) and a string array.
 */
class BinderToolkitModule(private val binder: IBinder, val callback: IBinder) : ToolkitModule {
    override fun register(code: Int, initial: Boolean) = subscription(3, code) { writeInt(if (initial) 1 else 0) }
    override fun unregister(code: Int) = subscription(4, code) {}
    private fun subscription(transaction: Int, code: Int, extra: Parcel.() -> Unit) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(ToolkitDescriptors.MODULE); data.writeStrongBinder(callback); data.writeInt(code); data.extra()
            gone { binder.transact(transaction, data, null, IBinder.FLAG_ONEWAY) }
        } finally { data.recycle() }
    }
    override fun get(code: Int): ToolkitValue? = call(binder, ToolkitDescriptors.MODULE, 2, {
        writeInt(code); writeIntArray(null); writeFloatArray(null); writeStringArray(null)
    }) { if (readInt() == 0) null else { val ints = createIntArray(); createFloatArray(); ToolkitValue(ints, createStringArray()) } }
    override fun send(command: Int, ints: IntArray?, strings: Array<String>?) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(ToolkitDescriptors.MODULE); data.writeInt(command)
            data.writeIntArray(ints); data.writeFloatArray(null); data.writeStringArray(strings)
            check(gone { binder.transact(1, data, null, IBinder.FLAG_ONEWAY) }) { "Command transaction rejected" }
        } finally { data.recycle() }
    }
}

/** The module callback Binder: transaction 1 carries one report. */
class ToolkitCallbackBinder(private val sink: (Int, ToolkitValue) -> Unit) : Binder() {
    init { attachInterface(null, ToolkitDescriptors.CALLBACK) }
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == INTERFACE_TRANSACTION) { reply?.writeString(ToolkitDescriptors.CALLBACK); return true }
        if (code != 1) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(ToolkitDescriptors.CALLBACK)
        val key = data.readInt(); val ints = data.createIntArray(); data.createFloatArray(); val strings = data.createStringArray()
        sink(key, ToolkitValue(ints, strings))
        return true
    }
}

private fun <T> gone(block: () -> T): T = try { block() } catch (e: RemoteException) { throw ToolkitGone(e.message ?: e.javaClass.simpleName, e) }

private fun <T> call(target: IBinder, descriptor: String, code: Int, write: Parcel.() -> Unit, read: Parcel.() -> T): T {
    val data = Parcel.obtain(); val reply = Parcel.obtain()
    try {
        data.writeInterfaceToken(descriptor); data.write()
        check(gone { target.transact(code, data, reply, 0) }) { "Binder transaction rejected" }
        reply.readException()
        return reply.read()
    } finally { reply.recycle(); data.recycle() }
}
