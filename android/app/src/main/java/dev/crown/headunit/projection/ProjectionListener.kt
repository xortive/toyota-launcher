package dev.crown.headunit.projection

import android.os.Binder
import android.os.Parcel
import android.os.PersistableBundle

/** Recovered native notification framing. No calls back into native code on its Binder thread. */
class ProjectionListener(private val event:(Int,String)->Unit,
                         private val bluetoothData:(PersistableBundle)->Unit = {}):Binder() {
    init { attachInterface(null,ProjectionProtocol.LISTENER_DESCRIPTOR) }
    override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
        if((code and 255) !in 1..2) return super.onTransact(code,data,reply,flags)
        data.enforceInterface(ProjectionProtocol.LISTENER_DESCRIPTOR)
        val notification=code ushr 8
        val message=when(notification) {
            100,107,108,109 -> "state=${data.readInt()}"
            101 -> "return to native UI"
            105 -> "code=${data.readInt()} length=${data.readInt()} text=${data.readString()}"
            106 -> "type=${data.readInt()} name=${data.readString()} text=${data.readString()}"
            110 -> if(data.readInt()!=0) {
                val bundle=PersistableBundle.CREATOR.createFromParcel(data)
                bluetoothData(bundle)
                listOf("\$CarPlay.AudioState","\$CarPlay.ConnectState","\$CarPlay.WifiApCtl","\$CarPlay.PhoneCpState").filter(bundle::containsKey)
                    .joinToString { "$it=${bundle.getInt(it)}" }
            } else "empty Bluetooth data"
            111 -> {
                val size=data.readInt()
                require(size in 0..65536) { "Invalid Bluetooth packet size" }
                if(size>0) data.readByteArray(ByteArray(size))
                "Bluetooth write: $size bytes (transport not implemented)"
            }
            113 -> when(val kind=data.readInt()) {
                1 -> PersistableBundle.CREATOR.createFromParcel(data).toString()
                else -> "now playing kind=$kind"
            }
            else -> "unhandled payload: ${data.dataAvail()} bytes"
        }
        event(notification,message)
        reply?.writeInt(0)
        return true
    }
}
