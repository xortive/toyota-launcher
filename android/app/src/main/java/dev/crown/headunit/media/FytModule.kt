package dev.crown.headunit.media

import android.content.*
import android.os.*
import dev.crown.headunit.data.FytVehicleSource
import java.util.concurrent.Executors

/** One serialized, reconnecting Toolkit connection per module. Commands are never replayed. */
class FytModule(private val context:Context,private val id:Int,private val codes:List<Int>,
    private val update:(Int,IntArray?,Array<String>?)->Unit,private val connection:(Boolean)->Unit,
    private val eventCodes:Set<Int> = emptySet()):ServiceConnection {
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    @Volatile private var binder:IBinder?=null
    private var toolkit:IBinder?=null
    private var listener:IBinder?=null
    private var bound=false
    private var running=false
    @Volatile private var generation=0
    private val retry=Runnable { bind() }
    private val death=IBinder.DeathRecipient { main.post { disconnected() } }
    private fun callback(epoch:Int,owner:IBinder)=object:Binder() {
        init { attachInterface(null,FytVehicleSource.CALLBACK_DESCRIPTOR) }
        override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
            if(code==INTERFACE_TRANSACTION) { reply?.writeString(FytVehicleSource.CALLBACK_DESCRIPTOR); return true }
            if(code!=1) return super.onTransact(code,data,reply,flags)
            data.enforceInterface(FytVehicleSource.CALLBACK_DESCRIPTOR)
            val key=data.readInt(); val ints=data.createIntArray(); data.createFloatArray(); val strings=data.createStringArray()
            main.post { if(running && epoch==generation && binder===owner) update(key,ints,strings) }
            return true
        }
    }
    fun start() { if(!running) { running=true; bind() } }
    private fun bind() {
        if(!running || bound) return
        bound=runCatching { context.bindService(Intent("com.syu.ms.toolkit").setComponent(ComponentName("com.syu.ms","app.ToolkitService")),this,Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if(!bound) disconnected()
    }
    override fun onServiceConnected(name:ComponentName,service:IBinder) {
        toolkit=service; val epoch=generation
        worker.execute {
            runCatching {
                service.linkToDeath(death,0)
                val module=call(service,FytVehicleSource.TOOLKIT_DESCRIPTOR,1,{writeInt(id)}) { readStrongBinder() } ?: error("Module missing")
                main.post {
                    if(!running || epoch!=generation) return@post
                    val callback=callback(epoch,module)
                    binder=module; listener=callback; connection(true)
                    worker.execute {
                        runCatching {
                            codes.forEach { key ->
                                subscribe(module,key,true,callback)
                                if(key in eventCodes)return@forEach
                                val initial=call(module,FytVehicleSource.MODULE_DESCRIPTOR,2,{
                                    writeInt(key); writeIntArray(null); writeFloatArray(null); writeStringArray(null)
                                }) { if(readInt()==0) null else { val ints=createIntArray(); createFloatArray(); Pair(ints,createStringArray()) } }
                                if(initial!=null) main.post { if(running && epoch==generation && binder===module) update(key,initial.first,initial.second) }
                            }
                        }.onFailure { main.post { if(epoch==generation) disconnected() } }
                    }
                }
            }.onFailure { main.post { if(epoch==generation) disconnected() } }
        }
    }
    fun send(command:Int,values:IntArray?=null,strings:Array<String>?=null,allowed:()->Boolean={true}) {
        val module=binder ?: return
        val epoch=generation
        worker.execute {
            if(epoch!=generation || binder!==module || !allowed()) return@execute
            runCatching {
                val data=Parcel.obtain()
                try {
                    data.writeInterfaceToken(FytVehicleSource.MODULE_DESCRIPTOR); data.writeInt(command)
                    data.writeIntArray(values); data.writeFloatArray(null); data.writeStringArray(strings)
                    check(module.transact(1,data,null,IBinder.FLAG_ONEWAY))
                } finally { data.recycle() }
            }.onFailure { main.post { if(epoch==generation) disconnected() } }
        }
    }
    /** Replay registered feedback after an observed hardware/profile change; never replay commands. */
    fun refresh(keys:List<Int>) {
        val module=binder ?: return;val epoch=generation
        worker.execute {
            if(epoch!=generation || binder!==module)return@execute
            runCatching {
                keys.distinct().filter { it in codes && it !in eventCodes }.forEach { key ->
                    if(epoch!=generation || binder!==module)return@forEach
                    val initial=call(module,FytVehicleSource.MODULE_DESCRIPTOR,2,{
                        writeInt(key);writeIntArray(null);writeFloatArray(null);writeStringArray(null)
                    }) { if(readInt()==0)null else { val ints=createIntArray();createFloatArray();Pair(ints,createStringArray()) } }
                    if(initial!=null)main.post { if(running && epoch==generation && binder===module)update(key,initial.first,initial.second) }
                }
            }.onFailure { main.post { if(epoch==generation)disconnected() } }
        }
    }
    private fun subscribe(module:IBinder,key:Int,register:Boolean,callback:IBinder) {
        val data=Parcel.obtain()
        try {
            data.writeInterfaceToken(FytVehicleSource.MODULE_DESCRIPTOR); data.writeStrongBinder(callback); data.writeInt(key)
            if(register) data.writeInt(if(key in eventCodes)0 else 1)
            module.transact(if(register)3 else 4,data,null,IBinder.FLAG_ONEWAY)
        } finally { data.recycle() }
    }
    private fun release() {
        val old=binder; val callback=listener; binder=null; listener=null
        if(old!=null && callback!=null) worker.execute { codes.forEach { runCatching { subscribe(old,it,false,callback) } } }
        toolkit?.let { runCatching { it.unlinkToDeath(death,0) } }; toolkit=null
        if(bound) { runCatching { context.unbindService(this) }; bound=false }
    }
    private fun disconnected() {
        if(!running) return
        generation++; release(); connection(false)
        main.removeCallbacks(retry); main.postDelayed(retry,3000)
    }
    override fun onServiceDisconnected(name:ComponentName)=disconnected()
    override fun onBindingDied(name:ComponentName)=disconnected()
    override fun onNullBinding(name:ComponentName)=disconnected()
    fun close() { running=false; generation++; main.removeCallbacksAndMessages(null); release(); worker.shutdown() }
    private fun <T> call(target:IBinder,descriptor:String,code:Int,write:Parcel.()->Unit,read:Parcel.()->T):T {
        val data=Parcel.obtain(); val reply=Parcel.obtain()
        try { data.writeInterfaceToken(descriptor); data.write(); check(target.transact(code,data,reply,0)); reply.readException(); return reply.read() }
        finally { data.recycle(); reply.recycle() }
    }
}
