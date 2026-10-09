package dev.crown.headunit.headunit

import org.junit.Assert.*
import org.junit.Test

class HeadunitStateTest {
    @Test fun startupAndReconnectDoNotSummonVolumePopup() {
        val detector=VolumeChanges()
        val initial=HeadunitState(connected=true,values=mapOf(2 to 8,3 to 0))
        assertFalse(detector.changed(initial))
        assertTrue(detector.changed(initial.apply(2,intArrayOf(9))))
        detector.baseline(initial)
        assertFalse(detector.changed(initial))
        assertFalse(detector.changed(initial.copy(connected=false)))
    }
    @Test fun muteChangesPopupWithoutChangingVolume() {
        val detector=VolumeChanges()
        val initial=HeadunitState(connected=true,values=mapOf(2 to 8,3 to 0))
        detector.baseline(initial)
        assertTrue(detector.changed(initial.apply(3,intArrayOf(1))))
        assertEquals(8,initial.apply(3,intArrayOf(1)).volume)
    }
    @Test fun equalizerUsesActualReportedBandsAndChipRange() {
        val state=HeadunitState().apply(1,intArrayOf(11)).apply(18,intArrayOf(0,63)).apply(18,intArrayOf(1,0)).apply(9,intArrayOf(0,10))
        assertEquals(listOf(0),state.bands); assertEquals(20,state.eqMaximum)
        assertEquals(20,state.eqValue(0,20)); assertNull(state.eqValue(0,21)); assertNull(state.eqValue(1,10))
    }
    @Test fun sourceLevelsAndSoundFieldStaySeparateFromScalarFeedback() {
        val state=HeadunitState().apply(12,intArrayOf(3,15)).apply(8,intArrayOf(8,9)).apply(27,intArrayOf(0,80))
        assertEquals(15,state.sources[3]); assertEquals(8,state.balance); assertEquals(9,state.fade); assertEquals(80,state.subLowPass)
        assertEquals(state,state.apply(8,intArrayOf(255,1))); assertEquals(state,state.apply(9,intArrayOf(255,1)))
        assertNull(state.apply(2,intArrayOf(255)).volume)
    }
}
