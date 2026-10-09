package dev.crown.headunit.projection

import android.content.Context
import dev.crown.headunit.media.MediaRepository

/** Audio ownership is shared with Radio and Bluetooth; receiver callbacks cannot select a source. */
class FytProjectionAudio(context:Context,private val event:(String)->Unit) {
    private val media=MediaRepository.get(context)
    fun start() { media.start() }
    fun selectMedia() { if(media.projectionSelected()) media.systemCommand(0,10) }
    private var voiceActive=false
    private var callActive=false
    fun voice(active:Boolean) { if(active!=voiceActive) { voiceActive=active; media.systemCommand(156,if(active) 1 else 0) } }
    fun call(active:Boolean) { if(active!=callActive) { callActive=active; media.systemCommand(159,if(active) 1 else 0) } }
    fun close() { voice(false); call(false) }
}
