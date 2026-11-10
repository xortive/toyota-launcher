package dev.crown.headunit.projection

enum class ProjectionBluetoothBackend { INTERNAL, EXTERNAL, UNKNOWN }
enum class ProjectionMixerCapability { ENABLED, DISABLED, UNKNOWN }

/** Absent, malformed and denied property reads cannot select a hardware branch. */
object ProjectionCapabilities {
    fun bluetooth(read:(String)->String):ProjectionBluetoothBackend = try {
        when(val type=read("sys.fyt.bluetooth_type").toIntOrNull()) {
            null -> ProjectionBluetoothBackend.UNKNOWN
            0 -> ProjectionBluetoothBackend.INTERNAL
            else -> if(type>0)ProjectionBluetoothBackend.EXTERNAL else ProjectionBluetoothBackend.UNKNOWN
        }
    } catch(_:Exception) { ProjectionBluetoothBackend.UNKNOWN }
    fun mixer(read:(String)->String):ProjectionMixerCapability = try {
        val board=read("ro.board.platform")
        if(board.startsWith("8830"))ProjectionMixerCapability.DISABLED else {
            val off=read("persist.lsec.cp.audiooff")
            if(off=="1")ProjectionMixerCapability.DISABLED else {
                val noMix=read("persist.lsec.cp.nomix")
                when {
                    noMix.toIntOrNull()?.let { it!=0 }==true -> ProjectionMixerCapability.DISABLED
                    board.isBlank() || off !in listOf("","0") || noMix.isNotEmpty() && noMix.toIntOrNull()==null -> ProjectionMixerCapability.UNKNOWN
                    else -> ProjectionMixerCapability.ENABLED // Factory's absent off/nomix defaults are zero.
                }
            }
        }
    } catch(_:Exception) { ProjectionMixerCapability.UNKNOWN }
}

/** Remember only our submitted routes. Unknown/disabled capability can release these, never enable one. */
class ProjectionMixerRoutes {
    private val submitted=mutableSetOf<Int>()
    fun reconcile(capability:ProjectionMixerCapability,snapshot:ProjectionAudioSnapshot,refreshNavigation:Boolean=false):List<ProjectionAudioRoute> {
        val desired=if(capability==ProjectionMixerCapability.ENABLED)buildSet {
            if(snapshot.voiceRoute)add(156)
            if(snapshot.callRoute)add(159)
            if(snapshot.navigationRoute)add(157)
        } else emptySet()
        // Factory native-audio-on callbacks repost 157. Renew only on that actual
        // callback, not a periodic timer or a metadata/playback notification.
        val enable=(desired-submitted) + if(refreshNavigation && 157 in desired)setOf(157) else emptySet()
        val effects=(submitted-desired).sorted().map { ProjectionAudioRoute(it,false) } +
            enable.sorted().map { ProjectionAudioRoute(it,true) }
        submitted.clear(); submitted.addAll(desired)
        return effects
    }
}
