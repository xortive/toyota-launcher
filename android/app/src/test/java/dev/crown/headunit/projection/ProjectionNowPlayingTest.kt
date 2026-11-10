package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class ProjectionNowPlayingTest {
    @Test fun partialUpdatesPreserveOtherFieldsAndExplicitEmptyTextClears() {
        val initial=ProjectionNowPlaying.EMPTY.merge(ProjectionNowPlayingUpdate(title="Track",artist="Artist",durationMs=20000,elapsedMs=1000,playbackStatus=1))
        val next=initial.merge(ProjectionNowPlayingUpdate(elapsedMs=3000,album="Album"))
        assertEquals("Track",next.title); assertEquals("Artist",next.artist); assertEquals(3000,next.elapsedMs)
        assertTrue(next.playing); assertEquals(20000,next.durationMs)
        val cleared=next.merge(ProjectionNowPlayingUpdate(title="",artworkPath=""))
        assertEquals("",cleared.title); assertNull(cleared.artworkPath); assertEquals("Album",cleared.album)
    }
    @Test fun malformedPlaybackAndTimingNeverInventState() {
        val initial=ProjectionNowPlaying(durationMs=10000,elapsedMs=1000,playbackStatus=2)
        val invalid=initial.merge(ProjectionNowPlayingUpdate(durationMs=-1,elapsedMs=11000,playbackStatus=99))
        assertEquals(initial,invalid); assertFalse(invalid.playing)
        assertNull(ProjectionNowPlaying.EMPTY.merge(ProjectionNowPlayingUpdate(playbackStatus=0)).playbackStatus)
        assertNull(initial.merge(ProjectionNowPlayingUpdate(durationMs=500)).elapsedMs)
    }
    @Test fun decoderUsesOemKeysAndIgnoresWrongTypesAndSentinels() {
        val update=NativeProjectionNotifications.nowPlaying(mapOf(
            "\$NowPlay.MediaItemTitle" to "Track", "\$NowPlay.MediaItemArtist" to "Artist",
            "\$NowPlay.Attr.PlaybackDurationInMs" to 40000,"\$NowPlay.PlaybackElapsedTimeInMs" to 1200,
            "\$NowPlay.PlaybackStatus" to 1,"\$NowPlay.PlaybackRepeatMode" to 2,
            "\$NowPlay.MediaItemAlbumTitle" to 5,"\$NowPlay.PlaybackShuffleMode" to -1))
        assertEquals("Track",update.title); assertEquals(40000,update.durationMs); assertEquals(1200,update.elapsedMs)
        assertEquals(1,update.playbackStatus); assertEquals(2,update.repeatMode)
        assertNull(update.album); assertNull(update.shuffleMode)
    }
    @Test fun emptySessionIsDistinctFromPausedMetadata() {
        val state=ProjectionNowPlaying.EMPTY.merge(ProjectionNowPlayingUpdate(title="Track",playbackStatus=2))
        assertTrue(state.hasMetadata); assertFalse(state.playing)
        assertFalse(ProjectionNowPlaying.EMPTY.hasMetadata); assertNull(ProjectionNowPlaying.EMPTY.playbackStatus)
    }
}
