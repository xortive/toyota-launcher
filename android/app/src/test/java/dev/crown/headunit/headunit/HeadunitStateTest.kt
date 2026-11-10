package dev.crown.headunit.headunit

import org.junit.Assert.*
import org.junit.Test

class HeadunitStateTest {
    @Test fun c32107sGainFeedbackAndWritesUseItsTwentyStepRange() {
        val s=HeadunitState(connected=true).apply(1,intArrayOf(10))
            .apply(18,intArrayOf(0,63)).apply(9,intArrayOf(0,20))
        assertEquals(20,s.eq[0]);assertEquals(10,s.eqMaximum/2)
        assertEquals(20,s.eqValue(0,20));assertNull(s.eqValue(0,21))
        assertEquals(s,s.apply(9,intArrayOf(0,21)))
        val older=s.apply(1,intArrayOf(6)).apply(18,intArrayOf(0,63))
        assertEquals(24,older.eqMaximum);assertEquals(24,older.eqValue(0,24))
        assertFalse(DspEq.supported(s))
    }
    @Test fun newerDu561ProfilesUseTwentyStepGainAndNeutralTen() {
        for(chip in listOf(17,18)) {
            val s=HeadunitState(connected=true).apply(1,intArrayOf(chip)).apply(18,intArrayOf(0,20)).apply(9,intArrayOf(0,20))
            assertEquals(20,s.eqMaximum);assertEquals(10,s.eqMaximum/2);assertEquals(20,s.eqValue(0,20))
            assertNull(s.eqValue(0,21));assertEquals(s,s.apply(9,intArrayOf(0,21)))
        }
    }
    @Test fun sourceTrimUsesKnownC7604ClampWhileRetainingTheServiceReport() {
        val s=HeadunitState(connected=true).apply(1,intArrayOf(11)).apply(12,intArrayOf(0,15))
        assertEquals(15,s.sources[0]);assertEquals(10,s.sourceValue(0));assertEquals(10,s.knownSourceMaximum)
        assertFalse(s.sourceWriteAllowed(0,11));assertTrue(s.sourceWriteAllowed(0,9));assertFalse(s.sourceWriteAllowed(3,5))
    }
    @Test fun unverifiedSourceProfilesKeepGlobalWriteRangeWithoutClaimingItsHardwareMaximum() {
        val s=HeadunitState(connected=true).apply(1,intArrayOf(7)).apply(12,intArrayOf(0,15))
        assertNull(s.knownSourceMaximum);assertEquals(20,s.sourceWriteMaximum);assertEquals(15,s.sourceValue(0))
        assertTrue(s.sourceWriteAllowed(0,20));assertFalse(s.sourceWriteAllowed(0,21))
    }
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
