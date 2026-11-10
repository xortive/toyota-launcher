package dev.crown.headunit.projection

import android.os.Binder
import android.os.Parcel
import android.os.PersistableBundle

/** Recovered native notification framing. No calls back into native code on its Binder thread. */
class ProjectionListener(private val event:(Int,String)->Unit,
                         private val bluetoothData:(PersistableBundle)->Unit = {},
                         private val typed:(NativeProjectionNotification)->Unit = {}):Binder() {
    init { attachInterface(null,ProjectionProtocol.LISTENER_DESCRIPTOR) }
    override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
        if((code and 255) !in 1..2) return super.onTransact(code,data,reply,flags)
        data.enforceInterface(ProjectionProtocol.LISTENER_DESCRIPTOR)
        val notification=code ushr 8
        val message=when(notification) {
            100,107,108,109 -> data.readInt().let { value ->
                NativeProjectionNotifications.integer(notification,value)?.let(typed); "state=$value"
            }
            101 -> { typed(NativeProjectionNotification.ReturnHome); "return to Home" }
            105 -> {
                val stateType=data.readInt(); val value=data.readInt()
                data.readString() // May contain identifiers; not required by recovered event handlers.
                typed(NativeProjectionNotifications.nativeEvent105(stateType,value))
                "code=$stateType value=$value"
            }
            106 -> {
                val type=data.readInt()
                data.readString(); data.readString()
                typed(NativeProjectionNotifications.diagnostic106(type))
                "type=$type"
            }
            110 -> if(data.readInt()!=0) {
                val bundle=PersistableBundle.CREATOR.createFromParcel(data)
                bluetoothData(bundle)
                bundle.getString("_btcmd")?.let { typed(NativeProjectionNotifications.bluetoothCommand(it)) }
                NativeProjectionNotifications.bundle(NativeProjectionNotifications.keys.filter(bundle::containsKey).associateWith { bundle.getInt(it) }).forEach(typed)
                listOf("\$CarPlay.AudioState","\$CarPlay.ConnectState","\$CarPlay.WifiApCtl","\$CarPlay.PhoneCpState").filter(bundle::containsKey)
                    .joinToString { "$it=${bundle.getInt(it)}" }
            } else "empty Bluetooth data"
            111 -> {
                val size=data.readInt()
                require(size in 0..65536) { "Invalid Bluetooth packet size" }
                val bytes=ByteArray(size)
                if(size>0)data.readByteArray(bytes)
                typed(NativeProjectionNotification.BluetoothWrite(bytes))
                "Bluetooth write: $size bytes"
            }
            113 -> when(val kind=data.readInt()) {
                1 -> {
                    val bundle=PersistableBundle.CREATOR.createFromParcel(data)
                    @Suppress("DEPRECATION")
                    val values=NativeProjectionNotifications.nowPlayingKeys.filter(bundle::containsKey).associateWith { bundle.get(it) }
                    typed(NativeProjectionNotification.NowPlaying(NativeProjectionNotifications.nowPlaying(values)))
                    "now playing update"
                }
                2 -> { typed(NativeProjectionNotification.NowPlayingReady); "now playing ready" }
                else -> "now playing kind=$kind"
            }
            else -> "unhandled payload: ${data.dataAvail()} bytes"
        }
        event(notification,message)
        reply?.writeInt(0)
        return true
    }
}
