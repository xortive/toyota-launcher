package dev.crown.headunit.projection

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.crown.headunit.media.AudioSource
import dev.crown.headunit.media.MediaRepository

/** Audio ownership is shared with Radio and Bluetooth; receiver callbacks cannot select a source. */
class FytProjectionAudio(context:Context,private val event:(String)->Unit,
    private val readMixerProperty:(String)->String=::readProperty,
    private val onChange:(ProjectionAudioSnapshot)->Unit={}) {
    private val media=MediaRepository.get(context)
    private val handler=Handler(Looper.getMainLooper())
    private val policy=ProjectionAudioPolicy(SystemClock::elapsedRealtime)
    private val mixerRoutes=ProjectionMixerRoutes()
    private var mixerIssue=false
    private var scheduledDeadline:Long?=null
    private var closed=false
    private var published:ProjectionAudioSnapshot?=null
    private val expiration=Runnable { synchronized(this) { if(!closed) { scheduledDeadline=null; apply(policy.expire()) } } }
    val snapshot:ProjectionAudioSnapshot get()=synchronized(this) { policy.snapshot }
    fun start() { media.start() }
    fun selectMedia() { if(media.projectionSelected()) media.systemCommand(0,10) }
    @Synchronized fun sourceChanged() { if(!closed) apply(policy.source(media.policy.selected==AudioSource.CARPLAY)) }
    @Synchronized fun media(active:Boolean) {
        if(closed)return
        // Apply selection before publishing an unsolicited native media-on event.
        apply(policy.source(media.policy.selected==AudioSource.CARPLAY))
        apply(policy.media(active))
    }
    @Synchronized fun carplayAudio(raw:Int) {
        if(closed)return
        when(val state=CarplayAudioState.decode(raw)) {
            is CarplayAudioState.Mixing -> {
                apply(policy.source(media.policy.selected==AudioSource.CARPLAY))
                apply(policy.media(state.active,restartGrace=!state.active),refreshNavigation=state.active)
            }
            is CarplayAudioState.Playback -> event("CarPlay playback status active=${state.active}; no mixer transition")
            null -> Unit
        }
    }
    @Synchronized fun navigation(active:Boolean,channel:String="native") { if(!closed) apply(policy.navigation(active,channel)) }
    @Synchronized fun voice(active:Boolean,channel:String="native") { if(!closed) apply(policy.voice(active,channel)) }
    @Synchronized fun call(active:Boolean,channel:String="native") { if(!closed) apply(policy.call(active,channel)) }
    @Synchronized fun reset() { if(!closed) apply(policy.reset()) }
    @Synchronized fun close() { if(closed)return; apply(policy.reset()); closed=true; handler.removeCallbacks(expiration) }
    private fun apply(update:ProjectionAudioUpdate,refreshNavigation:Boolean=false) {
        val capability=mixerCapability()
        if(capability==ProjectionMixerCapability.UNKNOWN && !mixerIssue)event("FYT mixer capability unavailable; verify headunit property access/configuration")
        mixerIssue=capability==ProjectionMixerCapability.UNKNOWN
        mixerRoutes.reconcile(capability,update.snapshot,refreshNavigation).forEach {
            media.systemCommand(it.command,if(it.active)1 else 0)
            event("FYT projection audio route=${it.command} active=${it.active}")
        }
        if(update.releaseDeadline!=scheduledDeadline) {
            handler.removeCallbacks(expiration); scheduledDeadline=update.releaseDeadline
            update.releaseDeadline?.let { handler.postDelayed(expiration,(it-SystemClock.elapsedRealtime()).coerceAtLeast(0)) }
        }
        if(update.snapshot!=published) {
            published=update.snapshot
            val value=update.snapshot
            event("audio signals media=${value.mediaPlaying} selected=${value.projectionSelected} guidance=${value.navigationFocus} voice=${value.voiceFocus} call=${value.callActive}")
            onChange(value)
        }
    }
    /** Factory CarLink.B() excludes the proprietary mixer on these firmware configurations. */
    private fun mixerCapability():ProjectionMixerCapability=ProjectionCapabilities.mixer(readMixerProperty)
    companion object {
        private fun readProperty(key:String):String {
            val properties=Class.forName("android.os.SystemProperties")
            val get=properties.getMethod("get",String::class.java,String::class.java)
            return get.invoke(null,key,"") as String
        }
    }
}
