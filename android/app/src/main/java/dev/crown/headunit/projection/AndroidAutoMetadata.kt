package dev.crown.headunit.projection

/** Actual enum numbers are supplied by the installed GAL protobuf version. */
object AndroidAutoMetadata {
    fun milliseconds(seconds:Int):Int?=(seconds.toLong()*1000).takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt()
    fun status(state:Int,playing:Int,paused:Int,stopped:Int,positionSeconds:Int,shuffle:Boolean,repeat:Boolean,repeatOne:Boolean)=
        ProjectionNowPlayingUpdate(elapsedMs=milliseconds(positionSeconds),playbackStatus=when(state) {
            playing -> 1; paused,stopped -> 2; else -> null
        },shuffleMode=if(shuffle)1 else 0,repeatMode=if(repeatOne)1 else if(repeat)2 else 0)
}
