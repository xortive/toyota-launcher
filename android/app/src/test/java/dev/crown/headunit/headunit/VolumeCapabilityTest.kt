package dev.crown.headunit.headunit

import org.junit.Assert.*
import org.junit.Test

class VolumeCapabilityTest {
    @Test fun fortyStepFeedbackRemainsUsableWithoutInventingExactMaximum() {
        for(value in 37..40) {
            val state=HeadunitState(connected=true,values=mapOf(2 to value))
            assertEquals(value,state.volume); assertNull(state.knownVolumeMaximum)
            assertTrue(state.volumeStepAllowed(false)); assertEquals(value<40,state.volumeStepAllowed(true))
        }
    }
    @Test fun knownRangesBoundRelativeVolumeCommands() {
        for(maximum in listOf(31,36,40)) {
            val state=HeadunitState(connected=true,maximumVolume=maximum,values=mapOf(2 to maximum))
            assertFalse(state.volumeStepAllowed(true)); assertNull(state.volumeStepCommand(true))
            assertArrayEquals(intArrayOf(-2),state.volumeStepCommand(false)!!.values)
            val next=state.apply(2,intArrayOf(maximum-1))
            assertEquals(0,next.volumeStepCommand(true)!!.command); assertArrayEquals(intArrayOf(-1),next.volumeStepCommand(true)!!.values)
            assertNull(state.apply(2,intArrayOf(maximum+1)).volume)
        }
    }
    @Test fun invalidFeedbackUnknownRangeAndDisconnectDoNotGenerateAbsoluteWrites() {
        val state=HeadunitState(connected=true,maximumVolume=99,values=mapOf(2 to 36,3 to 255))
        assertNull(state.knownVolumeMaximum); assertNull(state.muted)
        assertArrayEquals(intArrayOf(-1),state.volumeStepCommand(true)!!.values)
        assertNull(state.copy(connected=false).volumeStepCommand(true))
        assertNull(state.apply(2,intArrayOf(255)).volumeStepCommand(true))
        assertNull(state.apply(2,intArrayOf(0)).volumeStepCommand(false))
    }
    @Test fun extendingObservedVolumeDoesNotMakeInitialOrDuplicateFeedbackPopUp() {
        val detector=VolumeChanges(); val state=HeadunitState(connected=true,values=mapOf(2 to 37,3 to 0))
        assertFalse(detector.changed(state)); assertFalse(detector.changed(state))
        assertTrue(detector.changed(state.apply(2,intArrayOf(38))))
    }
}
