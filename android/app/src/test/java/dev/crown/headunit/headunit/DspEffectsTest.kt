package dev.crown.headunit.headunit

import org.junit.Assert.*
import org.junit.Test

class DspEffectsTest {
    private fun known()=DspEffects.previewReset(DspEffects.previewReset(DspEffects.previewReset(DspEffects.previewReset(
        HeadunitState(connected=true,values=mapOf(1 to 11,10 to 0),eq=mapOf(0 to 15),q=mapOf(0 to 70),frequencies=mapOf(0 to 63)),3),4),5),6)
    @Test fun du561AndC7738FiltersDoNotEnableUntracedEffectsOrRearDu561Writes() {
        for(chip in listOf(12,13)) {
            val s=known().copy(values=known().values+(1 to chip))
            assertTrue(DspEffects.valid(s,29,intArrayOf(65552,250)))
            assertTrue(DspEffects.valid(s,29,intArrayOf(65568,30)))
            assertEquals(chip==13,DspEffects.valid(s,29,intArrayOf(131104,30)))
            assertTrue(DspEffects.valid(s,24,intArrayOf(5)))
            assertFalse(DspEffects.valid(s.copy(filters=s.filters-65568),24,intArrayOf(5)))
            for(kind in listOf(3,6))assertFalse(DspEffects.valid(s,24,intArrayOf(kind)))
            for(command in listOf(32,63))assertFalse(DspEffects.valid(s,command,intArrayOf(65536,1)))
            assertNull(DspEffects.enabled(s,64));assertNull(DspEffects.enabled(s,32))
            val reset=DspEffects.previewReset(s,5)
            assertEquals(s.eq,reset.eq);assertEquals(s.q,reset.q);assertEquals(s.delays,reset.delays)
            assertEquals(20,reset.filters[65552]);assertEquals(200,reset.filters[65568])
        }
    }
    @Test fun filterTypesRequireReportedSupportedProfileAndCompleteFilterFeedback() {
        for(chip in listOf(12,13)) {
            val s=known().copy(values=known().values+(1 to chip)).apply(56,intArrayOf(0,0)).apply(56,intArrayOf(16,2))
            for(type in listOf(0,2,3))for(face in listOf(0,16))assertTrue(DspEffects.valid(s,56,intArrayOf(face,type)))
            assertFalse(DspEffects.valid(s,56,intArrayOf(0,1)));assertFalse(DspEffects.valid(s,56,intArrayOf(65552,2)))
            assertFalse(DspEffects.valid(s.copy(filters=s.filters-65568),56,intArrayOf(0,2)))
            assertFalse(DspEffects.valid(s.copy(connected=false),56,intArrayOf(0,2)))
            assertNull(DspEffects.filterType(s.copy(values=s.values+(1 to 11)),0))
        }
    }
    @Test fun invalidFilterTypeFeedbackRetiresOnlyAffectedFaceAndChipChangeClearsIt() {
        val s=known().copy(values=known().values+(1 to 12)).apply(56,intArrayOf(0,3)).apply(56,intArrayOf(16,2))
        val missing=s.apply(56,intArrayOf(16,1));assertNull(DspEffects.filterType(missing,16));assertEquals(3,DspEffects.filterType(missing,0))
        assertEquals(s,s.apply(56,intArrayOf(65552,2)));assertEquals(s,s.apply(56,intArrayOf()))
        assertNull(DspEffects.filterType(s.apply(56,intArrayOf(0)),0))
        assertTrue(s.apply(1,intArrayOf(13)).filterTypes.isEmpty())
        assertFalse(DspEffects.valid(s.apply(1,intArrayOf(13)),56,intArrayOf(0,2)))
    }
    @Test fun filterResetRestoresBothTypesWithoutDeletingEqOrChangingOtherGroups() {
        for(chip in listOf(12,13)) {
            val s=known().copy(values=known().values+(1 to chip),filterTypes=mapOf(0 to 2,16 to 3))
            val reset=DspEffects.previewReset(s,5)
            assertEquals(mapOf(0 to 0,16 to 0),reset.filterTypes)
            assertEquals(s.eq,reset.eq);assertEquals(s.q,reset.q);assertEquals(s.frequencies,reset.frequencies)
            assertEquals(s.bassGain,reset.bassGain);assertEquals(s.delays,reset.delays)
        }
    }
    @Test fun bassFrequencyUsesHzOnDu561AndIndicesOnC7738() {
        val du=known().copy(values=known().values+(1 to 12)).apply(30,intArrayOf(65536,30))
        assertTrue(DspEffects.valid(du,28,intArrayOf(65536,300)));assertFalse(DspEffects.valid(du,28,intArrayOf(65536,29)))
        assertFalse(DspEffects.valid(du,28,intArrayOf(131072,60)));assertNull(du.apply(30,intArrayOf(65536,7)).bassFrequency[65536])
        assertEquals("Off",DspEffects.bassFrequencyLabel(du,30));assertEquals("300 Hz",DspEffects.bassFrequencyLabel(du,300))
        val c=known().copy(values=known().values+(1 to 13))
        assertTrue(DspEffects.valid(c,28,intArrayOf(131072,7)));assertFalse(DspEffects.valid(c,28,intArrayOf(65536,8)))
        assertEquals("260 Hz",DspEffects.bassFrequencyLabel(c,7));assertNull(c.apply(30,intArrayOf(65536,60)).bassFrequency[65536])
    }
    @Test fun du561GainRetainsTwelveStepFeedbackButWritesStopAtAppliedTen() {
        val s=known().copy(values=known().values+(1 to 12)+(28 to 0)).apply(30,intArrayOf(65536,60)).apply(29,intArrayOf(65536,12))
        assertEquals(12,s.bassGain[65536]);assertEquals(10,DspEffects.bassLevel(s,65536))
        assertTrue(DspEffects.valid(s,27,intArrayOf(65536,10)));assertFalse(DspEffects.valid(s,27,intArrayOf(65536,11)))
        assertTrue(DspEffects.valid(s,26,intArrayOf(1)));assertFalse(DspEffects.valid(s.copy(values=s.values-28),26,intArrayOf(1)))
        assertFalse(DspEffects.valid(s.copy(values=s.values+(1 to 13)),26,intArrayOf(1)))
    }
    @Test fun bassRestoreModelsDu561RelatedDefaultsAndKeepsSavedEqAndFilters() {
        for(chip in listOf(12,13)) {
            val s=known().copy(values=known().values+(1 to chip)+(28 to 1)+(65 to 8),subLowPass=80)
                .apply(30,intArrayOf(65536,if(chip==12)60 else 7))
            assertTrue(DspEffects.valid(s,24,intArrayOf(4)))
            assertFalse(DspEffects.valid(s.copy(bassGain=s.bassGain-65536),24,intArrayOf(4)))
            val reset=DspEffects.previewReset(s,4)
            assertEquals(s.eq,reset.eq);assertEquals(s.q,reset.q);assertEquals(s.filters,reset.filters);assertEquals(s.filterTypes,reset.filterTypes)
            if(chip==12) {assertEquals(30,reset.bassFrequency[65536]);assertEquals(0,reset.values[28]);assertEquals(0,reset.values[64]);assertEquals(0,reset.values[65]);assertEquals(200,reset.subLowPass);assertNull(reset.values[26])}
            else {assertEquals(0,reset.bassFrequency[131072]);assertEquals(s.values,reset.values);assertEquals(s.subLowPass,reset.subLowPass)}
        }
    }
    @Test fun du561StereoFlagDoesNotAuthorizeC7604DelayControls() {
        val s=known().copy(values=known().values+(1 to 12)+(64 to 1)+(65 to 8))
        assertEquals(1,DspEffects.stereoWidening(s));assertNull(DspEffects.enabled(s,64))
        assertTrue(DspEffects.valid(s,64,intArrayOf(0)));assertFalse(DspEffects.valid(s,32,intArrayOf(69632,1)))
        assertFalse(DspEffects.valid(s,24,intArrayOf(3)))
        val c=s.copy(values=s.values+(1 to 11))
        assertNull(DspEffects.stereoWidening(c));assertEquals(1,DspEffects.enabled(c,64))
    }
    @Test fun spatialLevelRequiresItsOwnReportedDu561CapabilityAndBoundedRange() {
        val s=known().copy(values=known().values+(1 to 12)+(65 to 8))
        assertTrue(DspEffects.valid(s,65,intArrayOf(0)));assertTrue(DspEffects.valid(s,65,intArrayOf(10)))
        assertFalse(DspEffects.valid(s,65,intArrayOf(11)));assertNull(DspEffects.spatialLevel(s.apply(65,intArrayOf(11))))
        assertFalse(DspEffects.valid(s.copy(values=s.values-65),65,intArrayOf(1)))
        for(chip in listOf(11,13,14))assertFalse(DspEffects.valid(s.copy(values=s.values+(1 to chip)),65,intArrayOf(1)))
        assertFalse(DspEffects.valid(s.copy(connected=false),65,intArrayOf(1)))
        assertNull(DspEffects.spatialLevel(s.apply(1,intArrayOf(13))))
    }
    @Test fun c7738TimingUsesSurroundFlagAndSixIndependentDelayFaces() {
        val s=HeadunitState(connected=true,values=mapOf(1 to 13,32 to 1),delays=(DspEffects.channels.keys+listOf(65536,131072)).associateWith {10},surroundPosition=60 to 70)
        assertTrue(DspEffects.valid(s,32,intArrayOf(65536,100)));assertTrue(DspEffects.valid(s,30,intArrayOf(0)))
        assertFalse(DspEffects.valid(s.copy(values=s.values+(32 to 0)),32,intArrayOf(69632,20)))
        assertNull(DspEffects.enabled(s,32));assertFalse(DspEffects.valid(s,63,intArrayOf(0,10)))
        assertTrue(DspEffects.valid(s,24,intArrayOf(3)))
        assertFalse(DspEffects.valid(s.copy(delays=s.delays-131072),24,intArrayOf(3)))
        assertFalse(DspEffects.valid(s.copy(surroundPosition=null),24,intArrayOf(3)))
        val reset=DspEffects.previewReset(s.copy(values=s.values+(32 to 0)),3)
        assertEquals(0,reset.values[32]);assertEquals(25 to 25,reset.surroundPosition);assertEquals(0,reset.delays[65536])
        assertEquals(25,reset.delays[69632]);assertEquals(12,reset.delays[73728])
        assertEquals(s.eq,reset.eq);assertEquals(s.filters,reset.filters)
    }
    @Test fun c7738TimingAndPositionFeedbackRetireOnMalformedReportsAndChipChange() {
        val s=HeadunitState(connected=true,values=mapOf(1 to 13)).apply(34,intArrayOf(65536,50)).apply(70,intArrayOf(25,25))
        assertEquals(50,s.delays[65536]);assertEquals(25 to 25,s.surroundPosition)
        assertNull(s.apply(34,intArrayOf(65536,101)).delays[65536]);assertNull(s.apply(70,intArrayOf(101,20)).surroundPosition)
        val next=s.apply(1,intArrayOf(12));assertTrue(next.delays.isEmpty());assertNull(next.surroundPosition)
        assertFalse(DspEffects.valid(next,32,intArrayOf(65536,20)))
    }
    @Test fun filterFacesUseCorrectUnitsAndBoundsRatherThanGenericChannels() {
        val s=known()
        assertTrue(DspEffects.valid(s,29,intArrayOf(65552,250)))
        assertTrue(DspEffects.valid(s,29,intArrayOf(131104,30)))
        assertFalse(DspEffects.valid(s,29,intArrayOf(65552,251)))
        assertFalse(DspEffects.valid(s,29,intArrayOf(65568,250)))
        assertFalse(DspEffects.valid(s,29,intArrayOf(0,100)))
        assertEquals("Full",DspEffects.filterLabel(65552,20));assertEquals("Full",DspEffects.filterLabel(65568,200))
        assertEquals("3000 Hz",DspEffects.filterLabel(65568,30))
    }
    @Test fun bassIndexCannotReachFactoryOffByOneAndNeedsBothConfirmedFields() {
        val s=known()
        assertTrue(DspEffects.valid(s,28,intArrayOf(65536,7)))
        assertFalse(DspEffects.valid(s,28,intArrayOf(65536,8)))
        assertTrue(DspEffects.valid(s,27,intArrayOf(131072,12)))
        assertFalse(DspEffects.valid(s,27,intArrayOf(131072,13)))
        assertFalse(DspEffects.valid(s.copy(bassFrequency=emptyMap()),27,intArrayOf(65536,1)))
        assertFalse(DspEffects.valid(s,26,intArrayOf(1)))
    }
    @Test fun delayAndEnhancementHaveIndependentConfirmedEnableGates() {
        val s=known()
        assertTrue(DspEffects.valid(s,32,intArrayOf(69632,100)))
        assertFalse(DspEffects.valid(s.copy(values=s.values+(64 to 0)),32,intArrayOf(69632,1)))
        assertFalse(DspEffects.valid(s,63,intArrayOf(0,1)))
        assertTrue(DspEffects.valid(s.copy(values=s.values+(32 to 1)),63,intArrayOf(4,20)))
        assertFalse(DspEffects.valid(s.copy(values=s.values+(32 to 1)),63,intArrayOf(4,21)))
        assertFalse(DspEffects.valid(s.copy(values=s.values-64),64,intArrayOf(1)))
        assertEquals("0.08 ms",DspEffects.delayLabel(1));assertEquals("8.00 ms",DspEffects.delayLabel(100))
        assertFalse(DspEffects.valid(s,33,intArrayOf(1073741824,10)))
    }
    @Test fun resetRequiresCompleteGroupAndDoesNotFlattenOrEraseOtherGroups() {
        val s=known()
        for(kind in 3..6) {
            assertTrue(DspEffects.valid(s,24,intArrayOf(kind)))
            val reset=DspEffects.previewReset(s,kind)
            assertEquals(s.eq,reset.eq);assertEquals(s.q,reset.q);assertEquals(s.frequencies,reset.frequencies)
        }
        assertFalse(DspEffects.valid(s.copy(filters=s.filters-65552),24,intArrayOf(5)))
        assertEquals(mapOf(69632 to 25,73728 to 12,135168 to 12,139264 to 0),DspEffects.previewReset(s,3).delays)
        assertEquals(1,DspEffects.previewReset(s.copy(values=s.values+(64 to 0)),3).values[64])
        assertEquals(0,DspEffects.previewReset(s.copy(values=s.values+(32 to 1)),6).values[32])
    }
    @Test fun malformedFeedbackRetiresAffectedFieldAndChipChangeRetiresAllEffects() {
        val s=known()
        assertEquals(s,s.apply(31,intArrayOf(999,30)))
        assertNull(s.apply(31,intArrayOf(65568,201)).filters[65568])
        assertNull(s.apply(30,intArrayOf(65536,8)).bassFrequency[65536])
        assertNull(s.apply(34,intArrayOf(69632)).delays[69632])
        val next=s.apply(1,intArrayOf(7));assertTrue(next.filters.isEmpty());assertTrue(next.delays.isEmpty());assertTrue(next.enhancement.isEmpty())
        assertFalse(DspEffects.valid(next,24,intArrayOf(5)))
        assertEquals(s,s.apply(63,intArrayOf()))
    }
}
