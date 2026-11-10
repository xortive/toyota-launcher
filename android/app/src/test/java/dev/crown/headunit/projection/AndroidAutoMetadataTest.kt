package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class AndroidAutoMetadataTest {
    @Test fun secondsConversionRejectsSentinelsAndOverflow() {
        assertEquals(40000,AndroidAutoMetadata.milliseconds(40))
        assertNull(AndroidAutoMetadata.milliseconds(-1)); assertNull(AndroidAutoMetadata.milliseconds(Int.MAX_VALUE))
    }
    @Test fun actualGalPlayingPausedAndStoppedMapToSharedState() {
        val playing=AndroidAutoMetadata.status(2,2,3,1,5,true,false,false)
        assertEquals(1,playing.playbackStatus); assertEquals(5000,playing.elapsedMs); assertEquals(1,playing.shuffleMode)
        assertEquals(2,AndroidAutoMetadata.status(3,2,3,1,0,false,true,false).playbackStatus)
        assertEquals(2,AndroidAutoMetadata.status(1,2,3,1,0,false,false,false).playbackStatus)
        assertNull(AndroidAutoMetadata.status(99,2,3,1,0,false,false,false).playbackStatus)
        assertEquals(1,AndroidAutoMetadata.status(2,2,3,1,0,false,true,true).repeatMode)
    }
}
