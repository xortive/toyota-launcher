package dev.crown.headunit

import android.app.Activity
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.*
import dev.crown.headunit.projection.*
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** ADB-only Parcel framing and read-only privileged preflight; never starts or stops an AP. */
class ProjectionCoordinatorProbeActivity:Activity() {
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val notices=mutableListOf<NativeProjectionNotification>()
        val messages=mutableListOf<String>()
        val listener=ProjectionListener(event={ _,message -> messages.add(message) },typed=notices::add)
        fun transact(code:Int,body:(Parcel)->Unit) {
            val request=Parcel.obtain(); val reply=Parcel.obtain()
            try {
                request.writeInterfaceToken(ProjectionProtocol.LISTENER_DESCRIPTOR); body(request)
                request.setDataPosition(0)
                check(listener.transact((code shl 8) or 1,request,reply,0))
            } finally { request.recycle(); reply.recycle() }
        }
        val result=JSONObject()
        runCatching {
            var state=-1
            val callback=TetheringBridge.callback(this) { state=it }
            callback.javaClass.getMethod("onTetheringStarted").invoke(callback)
            check(state==0); callback.javaClass.getMethod("onTetheringFailed").invoke(callback); check(state==1)
            result.put("tetherCallbackLinkage",true)
        }.onFailure { result.put("tetherCallbackFailure",it.javaClass.simpleName) }
        runCatching {
            transact(109) { it.writeInt(1) }
            check(notices.single()==NativeProjectionNotification.WirelessRequest(true))
            result.put("binder109",true); notices.clear()
            val factoryActions=listOf(Triple(3,1,NativeProjectionNotification.WirelessRequest(true)),
                Triple(4,10,NativeProjectionNotification.ReturnHome),
                Triple(4,11,NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.OPEN)),
                Triple(4,12,NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CLOSE)),
                Triple(4,14,NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CUT)),
                Triple(4,15,NativeProjectionNotification.ReturnProjection),
                Triple(4,16,NativeProjectionNotification.Hotspot(true)),
                Triple(4,17,NativeProjectionNotification.Hotspot(false)),
                Triple(7,1,NativeProjectionNotification.UsbStartRequest))
            factoryActions.forEach { (code,value,expected) ->
                notices.clear(); transact(105) { it.writeInt(code); it.writeInt(value); it.writeString("private-phone-fixture") }
                check(notices.single()==expected)
            }
            result.put("native105Actions",true)
            notices.clear(); transact(105) { it.writeInt(99); it.writeInt(123); it.writeString("private-phone-fixture") }
            check(notices.single()==NativeProjectionNotification.Diagnostic(105,99,123))
            notices.clear(); transact(106) { it.writeInt(4); it.writeString("private-phone-fixture"); it.writeString("private-phone-fixture") }
            check(notices.single()==NativeProjectionNotification.Diagnostic(106,4))
            check(messages.none { it.contains("private-phone-fixture") }); result.put("nativeDiagnosticsRedacted",true)
            for(value in listOf(-2,-1,0,1)) {
                notices.clear(); transact(110) { it.writeInt(1); PersistableBundle().apply {
                    putInt("\$CarPlay.PhoneCpState",value)
                }.writeToParcel(it,0) }
                check(notices.single()==NativeProjectionNotification.PhoneCapability(value))
            }
            result.put("phoneCapabilityParcel",true)
            for(value in listOf(-1,0,1,2,3)) {
                notices.clear(); transact(107) { it.writeInt(value) }
                check(notices.single()==NativeProjectionNotification.Call(value))
            }
            result.put("callStateParcel",true); notices.clear()
            transact(110) {
                it.writeInt(1); PersistableBundle().apply {
                    putInt("\$CarPlay.WifiApCtl",1); putInt("\$CarPlay.PhoneCpState",4); putInt("\$CarPlay.ConnectState",4)
                }.writeToParcel(it,0)
            }
            check(notices.any { it==NativeProjectionNotification.Hotspot(true) })
            check(notices.none { it is NativeProjectionNotification.Connection }); result.put("hotspotBundle",true)
            notices.clear(); transact(111) { it.writeInt(2); it.writeByteArray(byteArrayOf(0,1)) }
            check((notices.single() as NativeProjectionNotification.BluetoothWrite).bytes.contentEquals(byteArrayOf(0,1)))
            result.put("bluetoothWritePayload",true)
            notices.clear(); transact(110) {
                it.writeInt(1); PersistableBundle().apply { putString("_btcmd","AT#SP") }.writeToParcel(it,0)
            }
            check(notices.single()==NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.OPEN))
            result.put("bluetoothControl",true)
            notices.clear(); transact(101) { }
            check(notices.single()==NativeProjectionNotification.ReturnHome); result.put("returnHome",true)
            notices.clear(); transact(113) {
                it.writeInt(1); PersistableBundle().apply {
                    putString("\$NowPlay.MediaItemTitle","Fixture track"); putInt("\$NowPlay.PlaybackStatus",1)
                    putInt("\$NowPlay.PlaybackElapsedTimeInMs",1200)
                }.writeToParcel(it,0)
            }
            val update=(notices.single() as NativeProjectionNotification.NowPlaying).update
            check(update.title=="Fixture track" && update.playbackStatus==1 && update.elapsedMs==1200)
            result.put("nowPlayingBundle",true)
            notices.clear(); transact(113) { it.writeInt(2) }
            check(notices.single()==NativeProjectionNotification.NowPlayingReady); result.put("nowPlayingReady",true)
        }.onFailure { result.put("binderFailure",it.javaClass.simpleName) }
        runCatching {
            val commands=mutableListOf<Int>()
            var stoppedAt=0L
            var preflightReply=129
            var rejectPreflight=false
            var missingPreflightReply=false
            val branding=NativeProjectionBranding.prepare(this)
            val native=object:android.os.Binder() {
                init { attachInterface(null,ProjectionProtocol.DESCRIPTOR) }
                override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
                    data.enforceInterface(ProjectionProtocol.DESCRIPTOR)
                    val command=code ushr 8; commands.add(command)
                    when(command) {
                        201 -> check(data.readInt()==0)
                        220 -> { stoppedAt=android.os.SystemClock.elapsedRealtime(); return true }
                        215 -> { reply?.writeInt(0); return true }
                        218 -> { check(android.os.SystemClock.elapsedRealtime()-stoppedAt>=100); repeat(11) { data.readInt() } }
                        213 -> {
                            check(data.readString()=="Home"); check(data.readString()==branding.path)
                            check(data.readInt()==180 && data.readInt()==180)
                            check(android.graphics.BitmapFactory.decodeFile(branding.path).let { bitmap ->
                                (bitmap.width==180 && bitmap.height==180).also { bitmap.recycle() }
                            })
                        }
                        214 -> check(data.readInt()==1)
                        223 -> check(data.readInt()==0)
                        226 -> {
                            check(data.readString()=="Fixture receiver"); check(data.readString()=="00:11:22:33:44:55")
                            // The native external path replays its cached wireless-ready flag on 226.
                            // Reading the same phone UUID list again would not produce a new event.
                            transact(109) { it.writeInt(1) }
                        }
                        227 -> {
                            check(data.readInt()==0)
                            if(rejectPreflight)return false
                            if(!missingPreflightReply)reply?.writeInt(preflightReply)
                            return true
                        }
                        229 -> { check(data.readInt()==1); check(PersistableBundle.CREATOR.createFromParcel(data).getString("_btcmd")=="SV") }
                        230 -> { check(data.readInt()==2); check(data.createByteArray()!!.contentEquals(byteArrayOf(7,9))) }
                    }
                    reply?.writeInt(1); return true
                }
            }
            val type=dev.crown.headunit.projection.NativeProjectionClient::class.java
            val client=type.getDeclaredConstructor(android.os.IBinder::class.java).apply { isAccessible=true }.newInstance(native)
            client.use {
                it.configure(dev.crown.headunit.projection.ProjectionViewport(),1,branding)
                check(commands==listOf(201,220,215,218,213,214,219,223))
                // Exercise the actual227 parcel independently of emulator-only property ownership.
                check(it.command(227,0)==129)
                check(NativeStartPreflight.evaluate(true,129).allowed)
                check(it.startPreflight().status==129)
                preflightReply=130; check(it.startPreflight().status==130)
                rejectPreflight=true; check(it.startPreflight().status==129)
                rejectPreflight=false; missingPreflightReply=true
                check(runCatching { it.startPreflight() }.exceptionOrNull() is IllegalStateException)
                notices.clear(); check(it.bluetoothIdentity("Fixture receiver","00:11:22:33:44:55")==1)
                check(notices.single()==NativeProjectionNotification.WirelessRequest(true))
                notices.clear(); check(it.bluetoothIdentity("Fixture receiver","00:11:22:33:44:55")==1)
                check(notices.single()==NativeProjectionNotification.WirelessRequest(true))
                check(it.bluetoothState("SV")==1); check(it.bluetoothBytes(byteArrayOf(7,9))==1)
            }
            result.put("nativeCommandOrder",true).put("driverSideParcel",true).put("bluetoothStateParcel",true).put("bluetoothDataParcel",true)
                .put("brandingParcel",true).put("wiredPreflightParcel",true).put("wiredPreflightFallback",true)
                .put("bluetoothBootstrapReplay",true)
        }.onFailure { result.put("nativeCommandFailure",it.javaClass.simpleName) }
        val worker=Executors.newSingleThreadExecutor()
        val handler=Handler(Looper.getMainLooper())
        val wifi=getSystemService(WifiManager::class.java)
        val before=wifi.wifiState
        val hotspot=WirelessHotspot(this,handler,{ task -> worker.execute(task) },{ _,_,_ -> },{ _,_,_ -> },{ })
        worker.execute {
            val issue=hotspot.probe()
            result.put("privilegedAccess",issue==null); result.put("setupFailure",issue ?: JSONObject.NULL)
            result.put("wifiUnchanged",before==wifi.wifiState)
            // No close: close is a lifecycle mutation. This preflight has no owner, receiver only.
            hotspot.disposeObserver()
            File(filesDir,"projection-coordinator-probe.json").writeText(result.toString(2))
            worker.shutdown(); handler.post { finish() }
        }
    }
}
