package dev.crown.headunit.projection

/** A partial native update. Null means absent; an empty string explicitly clears a field. */
data class ProjectionNowPlayingUpdate(
    val title:String?=null, val artist:String?=null, val album:String?=null,
    val artworkPath:String?=null, val durationMs:Int?=null, val elapsedMs:Int?=null,
    val playbackStatus:Int?=null, val shuffleMode:Int?=null, val repeatMode:Int?=null
)

/** Immutable session metadata. CarPlay's confirmed status values are 1=playing, 2=paused. */
data class ProjectionNowPlaying(
    val title:String="", val artist:String="", val album:String="", val artworkPath:String?=null,
    val durationMs:Int?=null, val elapsedMs:Int?=null, val playbackStatus:Int?=null,
    val shuffleMode:Int?=null, val repeatMode:Int?=null
) {
    val playing get()=playbackStatus==1
    val hasMetadata get()=title.isNotBlank() || artist.isNotBlank() || album.isNotBlank()
    fun merge(update:ProjectionNowPlayingUpdate):ProjectionNowPlaying {
        val duration=update.durationMs?.takeIf { it>=0 } ?: durationMs
        val elapsed=update.elapsedMs?.takeIf { it>=0 && (duration==null || it<=duration) } ?: elapsedMs
        return copy(title=update.title?.take(2048) ?: title,artist=update.artist?.take(2048) ?: artist,
            album=update.album?.take(2048) ?: album,
            artworkPath=if(update.artworkPath!=null)update.artworkPath.take(4096).takeIf { it.isNotBlank() } else artworkPath,
            durationMs=duration,elapsedMs=elapsed?.takeIf { duration==null || it<=duration },
            playbackStatus=update.playbackStatus?.takeIf { it in 1..2 } ?: playbackStatus,
            shuffleMode=update.shuffleMode?.takeIf { it>=0 } ?: shuffleMode,
            repeatMode=update.repeatMode?.takeIf { it>=0 } ?: repeatMode)
    }
    companion object {
        val EMPTY=ProjectionNowPlaying()
        val PREVIEW=ProjectionNowPlaying("Dreams","Fleetwood Mac","Rumours",durationMs=257000,elapsedMs=68000,playbackStatus=1)
    }
}
