package dev.crown.headunit.media

import dev.crown.headunit.model.PhoneState
import org.junit.Assert.*
import org.junit.Test

class BluetoothMediaFeedbackTest {
    private fun linked()=BluetoothState(connected=true,phone=PhoneState(phase=2),address="02:00:00:00:00:01")
    private fun rich()=linked().apply(0,null,arrayOf("Track"))
        .apply(2,intArrayOf(245000),null).apply(28,intArrayOf(83000),null)
        .apply(51,null,arrayOf("/data/cover.png")).apply(47,intArrayOf(7),null)
        .apply(43,intArrayOf(1),null).apply(34,intArrayOf(2),null)
    @Test fun timingUsesFactoryMilliseconds() {
        val s=rich(); assertEquals(245000,s.durationMs); assertEquals(83000,s.elapsedMs)
        assertEquals(0,s.apply(28,intArrayOf(0),null).elapsedMs)
        assertNull(s.apply(28,intArrayOf(245001),null).elapsedMs)
        assertNull(s.apply(2,intArrayOf(0),null).durationMs)
        assertNull(s.apply(28,intArrayOf(-1),null).elapsedMs)
    }
    @Test fun repeatedTitleKeepsTimingButNewTrackRetiresTimingAndArt() {
        val s=rich(); assertEquals(s,s.apply(0,null,arrayOf("Track")))
        val next=s.apply(0,null,arrayOf("Next"))
        assertNull(next.durationMs); assertNull(next.positionMs); assertNull(next.artworkPath)
        assertTrue(next.artworkVersion>s.artworkVersion)
    }
    @Test fun phoneChangeRetiresMedia() {
        val s=rich().apply(6,null,arrayOf("020000000002"))
        assertEquals("",s.title); assertNull(s.durationMs); assertNull(s.artworkPath)
        assertNull(s.codecId); assertNull(s.assistantActive); assertFalse(s.musicConnected)
    }
    @Test fun disconnectedPhoneCannotResurrectMediaFromLateFeedback() {
        val s=rich().apply(9,intArrayOf(0),null)
        val late=s.apply(0,null,arrayOf("Old")).apply(2,intArrayOf(245000),null)
            .apply(28,intArrayOf(83000),null).apply(51,null,arrayOf("/data/cover.png"))
            .apply(47,intArrayOf(7),null).apply(43,intArrayOf(1),null).apply(13,intArrayOf(1),null)
        assertEquals("",late.title); assertNull(late.artworkPath); assertNull(late.durationMs)
        assertNull(late.codecId); assertNull(late.assistantActive); assertFalse(late.playing)
    }
    @Test fun localArtworkRefreshesEvenWhenThePathIsReused() {
        val s=rich(); val next=s.apply(51,null,arrayOf("/data/cover.png"))
        assertEquals(s.artworkPath,next.artworkPath); assertTrue(next.artworkVersion>s.artworkVersion)
        for(path in listOf("https://example.com/cover.png","relative.png","/bad\u0000path","/"+"x".repeat(4096)))
            assertNull(next.apply(51,null,arrayOf(path)).artworkPath)
    }
    @Test fun knownCodecsUseFactoryNamesAndUnknownIdsStayUnknown() {
        assertEquals(listOf("SBC","MP3","AAC","FastStream","aptX","aptX Sprint","aptX HD","aptX LL"),
            (1..8).map { linked().apply(47,intArrayOf(it),null).codecLabel })
        val unknown=linked().apply(47,intArrayOf(9),null)
        assertNull(unknown.codecLabel); assertEquals(9,unknown.codecId)
        assertNull(unknown.apply(47,intArrayOf(-1),null).codecId)
    }
    @Test fun assistantFeedbackIsTriState() {
        val s=rich(); assertEquals(true,s.assistantActive)
        assertEquals(false,s.apply(43,intArrayOf(0),null).assistantActive)
        assertNull(s.apply(43,intArrayOf(3),null).assistantActive)
        assertNull(s.apply(43,null,null).assistantActive)
    }
    @Test fun a2dpLossClearsTrackButPreservesHfpAssistantFeedback() {
        val s=rich().apply(34,intArrayOf(0),null)
        assertEquals("",s.title); assertNull(s.durationMs); assertNull(s.artworkPath); assertNull(s.codecId)
        assertFalse(s.musicConnected); assertEquals(true,s.assistantActive)
        assertEquals(1,s.values[43])
    }
}
