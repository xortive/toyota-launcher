package dev.crown.headunit.projection

enum class ProjectionBluetoothControl { OPEN, CLOSE, CUT }

sealed interface NativeProjectionNotification {
    data object ReturnHome:NativeProjectionNotification
    data object ReturnProjection:NativeProjectionNotification
    data object UsbStartRequest:NativeProjectionNotification
    /** Numeric native event metadata only; payload strings may contain phone identifiers. */
    data class Diagnostic(val notification:Int,val code:Int,val value:Int?=null):NativeProjectionNotification
    data object NowPlayingReady:NativeProjectionNotification
    data class NowPlaying(val update:ProjectionNowPlayingUpdate):NativeProjectionNotification
    data class BluetoothControl(val control:ProjectionBluetoothControl):NativeProjectionNotification
    data class BluetoothWrite(val bytes:ByteArray):NativeProjectionNotification
    data class Connection(val state:Int):NativeProjectionNotification
    data class WirelessRequest(val requested:Boolean):NativeProjectionNotification
    data class Hotspot(val open:Boolean):NativeProjectionNotification
    data class PhoneCapability(val state:Int):NativeProjectionNotification
    data class BluetoothConnection(val state:Int):NativeProjectionNotification
    data class Audio(val state:Int):NativeProjectionNotification
    data class Call(val state:Int):NativeProjectionNotification {
        val active get()=state>0
        constructor(active:Boolean):this(if(active)1 else 0)
    }
    data class Voice(val active:Boolean):NativeProjectionNotification
    data class CapabilityError(val capability:String):NativeProjectionNotification
}
/** Decode values separately from Parcel framing so protocol policy is testable on the JVM. */
object NativeProjectionNotifications {
    /** Factory 105 is an EventManager envelope: its second integer is the event value,
     * despite the native logger calling it "len". Only recovered subscribers are mapped. */
    fun nativeEvent105(code:Int,value:Int):NativeProjectionNotification=when(code) {
        3 -> NativeProjectionNotification.WirelessRequest(value==1)
        4 -> when(value) {
            10 -> NativeProjectionNotification.ReturnHome
            11 -> NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.OPEN)
            12 -> NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CLOSE)
            14 -> NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CUT)
            15 -> NativeProjectionNotification.ReturnProjection
            16 -> NativeProjectionNotification.Hotspot(true)
            17 -> NativeProjectionNotification.Hotspot(false)
            else -> NativeProjectionNotification.Diagnostic(105,code,value)
        }
        7 -> if(value==1)NativeProjectionNotification.UsbStartRequest else NativeProjectionNotification.Diagnostic(105,code,value)
        else -> NativeProjectionNotification.Diagnostic(105,code,value)
    }
    fun diagnostic106(type:Int)=NativeProjectionNotification.Diagnostic(106,type)
    fun integer(code:Int,value:Int):NativeProjectionNotification?=when(code) {
        100 -> NativeProjectionNotification.Connection(value)
        107 -> NativeProjectionNotification.Call(value)
        108 -> NativeProjectionNotification.Voice(value==1)
        109 -> NativeProjectionNotification.WirelessRequest(value==1)
        else -> null
    }
    fun bundle(values:Map<String,Int>):List<NativeProjectionNotification> = values.mapNotNull { (key,value) -> when(key) {
        "\$CarPlay.WifiApCtl" -> when(value) { 0 -> NativeProjectionNotification.Hotspot(false); 1 -> NativeProjectionNotification.Hotspot(true); else -> null }
        "\$CarPlay.ConnectState" -> NativeProjectionNotification.BluetoothConnection(value)
        "\$CarPlay.PhoneCpState" -> NativeProjectionNotification.PhoneCapability(value)
        "\$CarPlay.AudioState" -> NativeProjectionNotification.Audio(value)
        else -> null
    } }
    fun bluetoothCommand(value:String):NativeProjectionNotification = when {
        value.startsWith("AT#SP") -> NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.OPEN)
        value.startsWith("AT#SH") -> NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CLOSE)
        value.startsWith("AT#CD") -> NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CUT)
        else -> NativeProjectionNotification.CapabilityError("Unsupported native Bluetooth control message")
    }
    fun nowPlaying(values:Map<String,Any?>):ProjectionNowPlayingUpdate {
        fun text(key:String)=values[key] as? String
        fun number(key:String)=(values[key] as? Int)?.takeIf { it>=0 }
        return ProjectionNowPlayingUpdate(
            title=text("\$NowPlay.MediaItemTitle"),artist=text("\$NowPlay.MediaItemArtist"),
            album=text("\$NowPlay.MediaItemAlbumTitle"),artworkPath=text("\$NowPlay.ArtworkFile"),
            durationMs=number("\$NowPlay.Attr.PlaybackDurationInMs"),elapsedMs=number("\$NowPlay.PlaybackElapsedTimeInMs"),
            playbackStatus=number("\$NowPlay.PlaybackStatus")?.takeIf { it in 1..2 },
            shuffleMode=number("\$NowPlay.PlaybackShuffleMode"),repeatMode=number("\$NowPlay.PlaybackRepeatMode"))
    }
    val nowPlayingKeys=listOf("\$NowPlay.MediaItemTitle","\$NowPlay.MediaItemArtist","\$NowPlay.MediaItemAlbumTitle",
        "\$NowPlay.ArtworkFile","\$NowPlay.Attr.PlaybackDurationInMs","\$NowPlay.PlaybackElapsedTimeInMs",
        "\$NowPlay.PlaybackStatus","\$NowPlay.PlaybackShuffleMode","\$NowPlay.PlaybackRepeatMode")
    val keys=listOf("\$CarPlay.WifiApCtl","\$CarPlay.ConnectState","\$CarPlay.PhoneCpState","\$CarPlay.AudioState")
}
