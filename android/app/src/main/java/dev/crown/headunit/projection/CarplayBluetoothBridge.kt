package dev.crown.headunit.projection

import java.io.Closeable
import java.util.concurrent.atomic.AtomicLong

/** Blocking I/O never owns projection. Every delivery rechecks both bridge and attempt epochs. */
class CarplayBluetoothBridge(
    private val create:()->Channel,
    private val launch:((()->Unit))->Unit,
    private val writeIO:((()->Unit))->Unit,
    private val enqueue:((()->Unit))->Unit,
    private val owns:(Long)->Boolean,
    private val state:(Long,String)->Unit,
    private val data:(Long,ByteArray)->Unit,
    private val failure:(Long,String)->Unit
) {
    interface Channel:Closeable {
        fun connect()
        fun read(buffer:ByteArray):Int
        fun write(bytes:ByteArray)
    }
    private val epoch=AtomicLong()
    @Volatile private var attempt=-1L
    @Volatile private var channel:Channel?=null
    private val lock=Any()
    private fun active(token:Long,id:Long)=epoch.get()==token && owns(id)
    private fun deliver(token:Long,id:Long,callback:()->Unit)=enqueue { if(active(token,id))callback() }
    fun open(id:Long) {
        close()
        attempt=id
        val token=epoch.get()
        launch {
            var candidate:Channel?=null
            var connected=false
            try {
                if(!active(token,id))return@launch
                candidate=create()
                synchronized(lock) {
                    if(!active(token,id)) { candidate.close(); return@launch }
                    channel=candidate
                }
                candidate.connect()
                if(!active(token,id))return@launch
                connected=true
                deliver(token,id) { state(id,"SV") }
                val buffer=ByteArray(1024)
                while(active(token,id)) {
                    val count=candidate.read(buffer)
                    if(count<0)break
                    if(count>0) { val bytes=buffer.copyOf(count); deliver(token,id) { data(id,bytes) } }
                }
            } catch(error:Exception) {
                deliver(token,id) { failure(id,"CarPlay Bluetooth ${if(connected)"read" else "connect"} failed (${error.javaClass.simpleName})") }
            } finally {
                candidate?.let { resource ->
                    runCatching { resource.close() }.onFailure { error ->
                        deliver(token,id) { failure(id,"CarPlay Bluetooth close failed (${error.javaClass.simpleName})") }
                    }
                }
                synchronized(lock) { if(channel===candidate)channel=null }
                if(connected)deliver(token,id) { state(id,"SS") }
            }
        }
    }
    fun write(id:Long,bytes:ByteArray) {
        val token=epoch.get()
        val current=channel
        if(current==null || attempt!=id) { if(owns(id))failure(id,"CarPlay Bluetooth write requested without an open bridge"); return }
        val payload=bytes.copyOf()
        writeIO {
            if(!active(token,id) || channel!==current)return@writeIO
            try { current.write(payload) }
            catch(error:Exception) {
                deliver(token,id) { failure(id,"CarPlay Bluetooth write failed (${error.javaClass.simpleName})"); close(id) }
            }
        }
    }
    /** Closing a connecting socket interrupts Android's blocking connect/read, including stale results. */
    fun close(id:Long?=null) {
        if(id!=null && id!=attempt)return
        val oldAttempt=attempt
        val old=synchronized(lock) { epoch.incrementAndGet(); channel.also { channel=null } }
        old?.let { resource ->
            runCatching { resource.close() }.onFailure { error ->
                if(owns(oldAttempt))failure(oldAttempt,"CarPlay Bluetooth close failed (${error.javaClass.simpleName})")
            }
        }
        if(old!=null && owns(oldAttempt))state(oldAttempt,"SS")
    }
}
