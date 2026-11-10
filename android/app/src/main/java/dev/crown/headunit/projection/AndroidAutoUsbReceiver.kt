package dev.crown.headunit.projection

import android.content.Context
import android.hardware.usb.*
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.ScheduledExecutorService
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
import dev.crown.headunit.media.MediaRepository

/** Runs on ProjectionService's serial worker. USB permission is the normal Android system grant. */
class AndroidAutoUsbReceiver(private val context:Context,private val dispatch:(()->Unit)->Unit,
    private val scheduler:ScheduledExecutorService,private val event:(String)->Unit,private val state:(Long,Int)->Unit,
    private val progress:(Long,String)->Unit,private val failed:(Long,String)->Unit,
    private val audio:(Long,String,Boolean)->Unit,
    private val nowPlaying:(Long,ProjectionNowPlayingUpdate)->Unit={ _,_ -> },
    private val phoneNotice:(Long,String?)->Unit={ _,_ -> },
    private val switchPhone:(Long,AutoDevice,(AutoSwitchStatus)->Unit)->Unit={ _,_,done ->done(AutoSwitchStatus.INTERNAL_ERROR) },
    private val switchReply:(Long,AutoSwitchRequest,AutoSwitchStatus,(AutoSwitchStatus)->Unit)->Unit={ _,_,status,reply ->reply(status) },
    private val returnHome:(Long)->Unit={}):AutoCloseable {
    private val manager=context.getSystemService(UsbManager::class.java)
    private val view=SurfaceView(context) // Verification endpoint only; video uses the launcher's Surface.
    private var runtime:OemAutoRuntime?=null
    private var session:AndroidAutoSession?=null
    private var deviceName:String?=null
    var wirelessActive=false; private set
    val phoneAddress get()=session?.phoneAddress
    private var requested:String?=null
    private var attempt=0L
    @Volatile private var epoch=0L
    private var enumeration:ScheduledFuture<*>?=null
    var awaitingAccessory=false; private set
    private var surface:Surface?=null
    private var closed=false
    private var retiring=false
    private var retirementFailed=false
    private val stoppedCallbacks=mutableListOf<(Boolean)->Unit>()
    fun inputChanged(generation:Long,selected:Boolean,mayPlay:Boolean) {
        if(closed || retiring || retirementFailed)return
        attempt=generation
        val devices=manager.deviceList.values
        val device=devices.singleOrNull { candidate(it) }
        if(session!=null) {
            if(!selected || (!wirelessActive && devices.none { it.deviceName==deviceName })) {
                val old=attempt; stop(); failed(old,"Android Auto USB detached")
            } else session?.setAudioEnabled(mayPlay)
            return
        }
        if(!selected || device==null)return
        if(!manager.hasPermission(device)) {
            val id="${device.deviceName}:${device.deviceId}"
            if(requested!=id) {
                requested=id; MediaRepository.get(context).requestProjectionUsbAccess(attempt)
                event("Allow USB access to connect Android Auto")
                progress(attempt,"usb-permission-request")
            }
            return
        }
        try {
            if(!ProjectionUsb.accessory(device.vendorId,device.productId)) {
                if(awaitingAccessory)return
                check(switchAccessory(device)) { "USB phone rejected Android Auto accessory mode" }
                awaitingAccessory=true
                progress(attempt,"accessory-switch")
                val expected=epoch; val id=attempt
                enumeration=scheduler.schedule({ if(epoch==expected && awaitingAccessory) {
                    awaitingAccessory=false; failed(id,"Android Auto accessory did not re-enumerate within 10 seconds")
                } },10,TimeUnit.SECONDS)
                return
            }
            enumeration?.cancel(false); enumeration=null; awaitingAccessory=false
            progress(attempt,"accessory-enumerated")
            val r=runtime ?: OemAutoRuntime(context).also { runtime=it }
            val created=newSession(r)
            session=created; deviceName=device.deviceName
            created.prepare(view,MediaRepository.get(context).bluetooth.localAddress.orEmpty())
            created.surface(surface); created.start(device,mayPlay)
        } catch(e:Throwable) {
            val id=attempt; stop(); failed(id,"Android Auto USB setup failed (${(e.cause ?: e).javaClass.simpleName})")
        }
    }
    private fun newSession(r:OemAutoRuntime):AndroidAutoSession {
        val expected=epoch; val id=attempt
        return AndroidAutoSession(context,r,dispatch,event,{ value -> if(epoch==expected)state(id,value) },
            { kind,active -> if(epoch==expected)audio(id,kind,active) },
            nowPlaying={ update -> if(epoch==expected)nowPlaying(id,update) },
            returnHome={ if(epoch==expected)returnHome(id) },
            progress={ milestone -> if(epoch==expected)progress(id,milestone) },
            phoneNotice={ message -> if(epoch==expected)phoneNotice(id,message) },
            switchPhone={device,done -> if(epoch==expected)switchPhone(id,device,done) },
            switchReply={request,status,reply -> if(epoch==expected)switchReply(id,request,status,reply) },
            videoFailed={ message -> if(epoch==expected)failed(id,message) }) {
            if(epoch==expected) { stop(); failed(id,"Android Auto session disconnected") }
        }
    }
    private fun switchAccessory(device:UsbDevice):Boolean {
        val connection=manager.openDevice(device) ?: return false
        try {
            val protocol=ByteArray(2)
            if(connection.controlTransfer(0xc0,51,0,0,protocol,2,500)!=2)return false
            if((protocol[0].toInt() and 255) or ((protocol[1].toInt() and 255) shl 8)<1)return false
            val strings=listOf("Android","Android Auto","Android Auto","1.0","http://www.android.com/auto","ToyotaLauncher")
            strings.forEachIndexed { index,text ->
                val bytes=(text+"\u0000").toByteArray(Charsets.UTF_8)
                if(connection.controlTransfer(0x40,52,0,index,bytes,bytes.size,500)!=bytes.size)return false
            }
            MediaRepository.get(context).preserveProjectionChoice()
            return connection.controlTransfer(0x40,53,0,0,null,0,500)==0
        } finally { connection.close() }
    }
    fun startWireless(generation:Long,socket:java.net.Socket,wifi:AutoWifiNetwork,mayPlay:Boolean) {
        check(session==null && !closed && !retiring && !retirementFailed)
        attempt=generation
        val r=runtime ?: OemAutoRuntime(context).also { runtime=it }
        val created=newSession(r)
        session=created; wirelessActive=true
        try {
            created.prepare(view,MediaRepository.get(context).bluetooth.localAddress.orEmpty(),wifi)
            created.surface(surface)
            created.startTransport(r.new("com.google.android.projection.transport.net.TcpTransport",socket),mayPlay)
        } catch(e:Throwable) { socket.close(); stop(); throw e }
    }
    fun surface(value:Surface?) { surface=value; session?.surface(value) }
    fun key(code:Int) { session?.key(code) }
    fun touch(motion:MotionEvent) { session?.touch(motion) }
    fun audioEnabled(enabled:Boolean) { session?.setAudioEnabled(enabled) }
    fun calling(active:Boolean) { session?.calling(active) }
    fun night(enabled:Boolean) { session?.night(enabled) }
    fun stopAfterResponse(response:()->Unit,done:(Boolean)->Unit):Boolean {
        val old=session ?: return false
        if(closed || retiring || retirementFailed)return false
        val accepted=old.closeAfterResponse(response) {clean ->
            retirementFailed=retirementFailed || !old.ownershipReleased;retiring=false
            val waiting=stoppedCallbacks.toList();stoppedCallbacks.clear()
            done(clean && !retirementFailed);waiting.forEach {it(!retirementFailed)}
        }
        if(accepted) {epoch++;session=null;deviceName=null;wirelessActive=false;retiring=true}
        return accepted
    }
    fun stop(done:(Boolean)->Unit={}) {
        stoppedCallbacks.add(done)
        if(retiring)return
        epoch++; enumeration?.cancel(false); enumeration=null; awaitingAccessory=false; requested=null
        val old=session; session=null; deviceName=null; wirelessActive=false
        fun complete(clean:Boolean,owned:Boolean=clean) {
            retirementFailed=retirementFailed || !owned
            retiring=false
            val callbacks=stoppedCallbacks.toList(); stoppedCallbacks.clear(); callbacks.forEach { it(clean && !retirementFailed) }
        }
        if(old==null)complete(!retirementFailed)
        else { retiring=true; old.close {clean ->complete(clean,old.ownershipReleased)} }
    }
    override fun close() { closed=true; stop() }
    companion object {
        fun candidate(device:UsbDevice)=ProjectionUsb.candidate(device.vendorId,device.productId,
            (0 until device.interfaceCount).map { device.getInterface(it).interfaceClass })
    }
}
