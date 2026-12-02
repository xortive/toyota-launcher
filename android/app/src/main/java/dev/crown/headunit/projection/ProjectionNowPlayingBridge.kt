package dev.crown.headunit.projection

import android.os.Handler
import dev.crown.headunit.media.MediaRepository

/**
 * Projection now-playing state. Updates arrive on the projection worker; observers run on the main thread.
 * Each update is also published to FYT's shared media module (system command 23/10) for the factory widgets.
 */
class ProjectionNowPlayingBridge(private val media:MediaRepository,private val main:Handler,private val alive:()->Boolean,
                                 private val event:(String)->Unit) {
    @Volatile var value=ProjectionNowPlaying.EMPTY; private set
    private val observers=mutableSetOf<(ProjectionNowPlaying)->Unit>()
    /** Main thread. */
    fun observe(observer:(ProjectionNowPlaying)->Unit) { observers.add(observer); observer(value) }
    fun unobserve(observer:(ProjectionNowPlaying)->Unit) { observers.remove(observer) }
    fun clearObservers() { observers.clear() }
    /** Worker. */
    fun update(update:ProjectionNowPlayingUpdate) {
        event("now playing accepted title=${update.title!=null} artist=${update.artist!=null} album=${update.album!=null} titleText=${!update.title.isNullOrBlank()} artistText=${!update.artist.isNullOrBlank()} albumText=${!update.album.isNullOrBlank()} artwork=${update.artworkPath!=null} duration=${update.durationMs!=null} elapsed=${update.elapsedMs!=null} playback=${update.playbackStatus}")
        value=value.merge(update)
        notifyObservers()
        listOf(update.title,update.artist,update.album).forEachIndexed { field,text -> if(text!=null)media.systemCommand(23,10,field,strings=arrayOf(text.take(2048))) }
        update.playbackStatus?.let { if(it in 1..2)media.systemCommand(23,10,3,if(it==1)0 else 2) }
        value.elapsedMs?.let { position -> value.durationMs?.let { duration -> media.systemCommand(23,10,5,position,duration) } }
        update.shuffleMode?.takeIf { it>=0 }?.let { media.systemCommand(23,10,6,it) }
        update.repeatMode?.takeIf { it>=0 }?.let { media.systemCommand(23,10,7,it) }
        update.artworkPath?.let { media.systemCommand(23,10,11,strings=arrayOf(it.take(4096))) }
    }
    /** Worker. */
    fun clear() {
        value=ProjectionNowPlaying.EMPTY
        repeat(3) { media.systemCommand(23,10,it,strings=arrayOf("")) }; media.systemCommand(23,10,3,2)
        notifyObservers()
    }
    private fun notifyObservers() { main.post { if(alive())observers.toList().forEach { it(value) } } }
}
