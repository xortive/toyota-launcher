package dev.crown.headunit.projection

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.crown.headunit.media.FytModule
import dev.crown.headunit.media.MediaRepository
import java.util.UUID
import java.util.concurrent.Executors

/** Factory external FYT control plus its type=0 Android RFCOMM bridge. No identifiers are logged. */
class CarplayBluetoothTransport(context:Context,private val enqueue:((()->Unit))->Unit,
    private val owns:(Long)->Boolean,private val sendState:(Long,String)->Unit,
    private val sendData:(Long,ByteArray)->Unit,private val fail:(Long,String)->Unit) {
    private val media=MediaRepository.get(context)
    private val main=Handler(Looper.getMainLooper())
    private val readers=Executors.newCachedThreadPool()
    private val writes=Executors.newSingleThreadExecutor()
    private var bridge:CarplayBluetoothBridge?=null
    private var timeout:Runnable?=null
    private var wasCut=false
    private var advertised:String?=null
    private var advertisedAttempt=-1L
    @Volatile private var multiDevice=false
    private val bt=FytModule(context,2,listOf(62),{ _,values,_ -> multiDevice=values?.firstOrNull()==1 },{})
    fun start()=bt.start()
    /** Call after receiver registration and Bluetooth identity changes. Reset for a new Binder. */
    fun receiverReady() { advertised=null; advertisedAttempt=-1 }
    fun sync(attempt:Long,address:String?,connected:Boolean,wireless:Boolean=true) {
        if(!owns(attempt) || !wireless)return
        if(!CarplayBluetoothPolicy.needsAdvertisement(wireless,connected,address)) {
            if(advertised!=null) { advertised=null; advertisedAttempt=-1; sendState(attempt,"IA"); close() }
            return
        }
        when(backend()) {
            ProjectionBluetoothBackend.UNKNOWN -> { receiverReady(); close(); fail(attempt,"CarPlay Bluetooth capability unavailable; verify headunit property access/configuration"); return }
            ProjectionBluetoothBackend.EXTERNAL -> { receiverReady(); close(); return }
            ProjectionBluetoothBackend.INTERNAL -> Unit
        }
        if(advertised==address && advertisedAttempt==attempt)return
        try {
            val adapter=BluetoothAdapter.getDefaultAdapter() ?: error("Android Bluetooth unavailable")
            val device=adapter.bondedDevices.singleOrNull { it.address.equals(address,true) } ?: return
            val states=CarplayBluetoothPolicy.advertisement(device.uuids?.map { it.uuid.toString() }.orEmpty())
            if(states.isEmpty())return
            advertised=address; advertisedAttempt=attempt
            states.forEach { sendState(attempt,it) }
        } catch(error:Exception) { fail(attempt,"CarPlay Bluetooth identity lookup failed (${error.javaClass.simpleName})") }
    }
    private fun backend()=ProjectionCapabilities.bluetooth { key ->
        Class.forName("android.os.SystemProperties").getMethod("get",String::class.java,String::class.java)
            .invoke(null,key,"") as String
    }
    fun open(attempt:Long,address:String?) {
        if(!owns(attempt))return
        when(backend()) {
            ProjectionBluetoothBackend.UNKNOWN -> { close(); fail(attempt,"CarPlay Bluetooth capability unavailable; verify headunit property access/configuration"); return }
            ProjectionBluetoothBackend.EXTERNAL -> { close(); return } // Native receiver owns this branch.
            ProjectionBluetoothBackend.INTERNAL -> Unit
        }
        close()
        val transport=CarplayBluetoothBridge({
            val adapter=BluetoothAdapter.getDefaultAdapter() ?: error("Android Bluetooth unavailable")
            val device=adapter.bondedDevices.singleOrNull { it.address.equals(address,true) }
                ?: error("Current phone is not bonded to Android Bluetooth")
            check(CarplayBluetoothPolicy.supports(device.uuids?.map { it.uuid.toString() }.orEmpty())) { "Current phone lacks CarPlay Bluetooth service" }
            val socket=device.createRfcommSocketToServiceRecord(UUID.fromString(CarplayBluetoothPolicy.UUID))
            object:CarplayBluetoothBridge.Channel {
                override fun connect()=socket.connect()
                override fun read(buffer:ByteArray)=socket.inputStream.read(buffer)
                override fun write(bytes:ByteArray) { socket.outputStream.write(bytes); socket.outputStream.flush() }
                override fun close()=socket.close()
            }
        },{ readers.execute(it) },{ writes.execute(it) },enqueue,owns,{ id,value ->
            if(value=="SV")cancelTimeout()
            sendState(id,value)
        },sendData,{ id,error->cancelTimeout(); fail(id,error) })
        bridge=transport
        val deadline=Runnable { enqueue { if(bridge===transport && owns(attempt)) { transport.close(attempt); fail(attempt,"CarPlay Bluetooth connect timed out") } } }
        timeout=deadline; main.postDelayed(deadline,15000)
        transport.open(attempt)
    }
    fun write(attempt:Long,bytes:ByteArray) {
        if(!owns(attempt))return
        when(backend()) {
            ProjectionBluetoothBackend.UNKNOWN -> { close(); fail(attempt,"CarPlay Bluetooth capability unavailable; verify headunit property access/configuration"); return }
            ProjectionBluetoothBackend.EXTERNAL -> { fail(attempt,"Native Bluetooth write requires the Android Bluetooth bridge; this unit uses external FYT Bluetooth"); return }
            ProjectionBluetoothBackend.INTERNAL -> Unit
        }
        val current=bridge
        if(current==null)fail(attempt,"CarPlay Bluetooth write requested without an open bridge") else current.write(attempt,bytes)
    }
    fun cut(active:Boolean) {
        val command=CarplayBluetoothPolicy.cut(active,multiDevice,media.bluetooth.address,media.bluetooth.phone.phase ?: 0,wasCut) ?: return
        wasCut=active
        bt.send(command.code,command.values?.toIntArray(),command.strings?.toTypedArray())
    }
    private fun cancelTimeout() { timeout?.let(main::removeCallbacks); timeout=null }
    fun close() { cancelTimeout(); bridge?.close(); bridge=null }
    /** The final cut(false) command is already queued on the Bluetooth module lane, so closing afterwards still sends it. */
    fun shutdown() { close(); cut(false); bt.close(); readers.shutdownNow(); writes.shutdownNow() }
}
