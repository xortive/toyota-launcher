package dev.crown.headunit.projection

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler

/**
 * Main thread. Holds the Android audio focus requests that mirror the projection audio plan: music, auxiliary
 * (factory navigation mixer), guidance and speech. [mediaLost] runs when another app permanently takes music focus.
 */
class ProjectionFocus(private val manager:AudioManager,private val handler:Handler,private val event:(String)->Unit,
                      private val mediaLost:(attempt:Long)->Unit) {
    private var media:AudioFocusRequest?=null
    private var auxiliary:AudioFocusRequest?=null
    private var voice:AudioFocusRequest?=null
    private var navigation:AudioFocusRequest?=null
    private var observedPlan:ProjectionFocusPlan?=null
    val holdsMedia get()=media!=null
    fun sync(plan:ProjectionFocusPlan,attempt:Long) {
        if(plan!=observedPlan) {
            observedPlan=plan
            event("audio focus plan attempt=$attempt music=${plan.music} auxiliary=${plan.auxiliary} guidance=${plan.guidance} speech=${plan.speech}")
        }
        fun request(wanted:Boolean,current:AudioFocusRequest?,stream:Int,gain:Int):AudioFocusRequest? {
            if(!wanted) {
                current?.let { manager.abandonAudioFocusRequest(it); event("audio focus release attempt=$attempt stream=$stream") }
                return null
            }
            if(current!=null)return current
            val next=focus(stream,gain,attempt)
            val result=manager.requestAudioFocus(next)
            event("audio focus request attempt=$attempt stream=$stream gain=$gain result=$result")
            return if(result==AudioManager.AUDIOFOCUS_REQUEST_GRANTED)next else null
        }
        if(!plan.speech)voice=request(false,voice,AudioManager.STREAM_VOICE_CALL,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        media=request(plan.music,media,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN)
        auxiliary=request(plan.auxiliary,auxiliary,AudioManager.STREAM_SYSTEM,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        navigation=request(plan.guidance,navigation,AudioManager.STREAM_SYSTEM,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        if(plan.speech)voice=request(true,voice,AudioManager.STREAM_VOICE_CALL,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
    }
    fun release() {
        media?.let(manager::abandonAudioFocusRequest); media=null
        auxiliary?.let(manager::abandonAudioFocusRequest); auxiliary=null
        navigation?.let(manager::abandonAudioFocusRequest); navigation=null
        voice?.let(manager::abandonAudioFocusRequest); voice=null
    }
    private fun focus(stream:Int,gain:Int,attempt:Long):AudioFocusRequest {
        lateinit var request:AudioFocusRequest
        request=AudioFocusRequest.Builder(gain)
            .setAudioAttributes(AudioAttributes.Builder().setLegacyStreamType(stream).build())
            .setOnAudioFocusChangeListener({ change ->
                event("audio focus change attempt=$attempt stream=$stream change=$change")
                if(stream==AudioManager.STREAM_MUSIC && change==AudioManager.AUDIOFOCUS_LOSS && media===request)mediaLost(attempt)
            },handler).build()
        return request
    }
}
