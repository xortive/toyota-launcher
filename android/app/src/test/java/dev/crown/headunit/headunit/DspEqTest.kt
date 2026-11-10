package dev.crown.headunit.headunit

import org.junit.Assert.*
import org.junit.Test

class DspEqTest {
    @Test fun du561AndC7738EditOnlyConfirmed36BandParametersWithDirectQScale() {
        for(chip in listOf(12,13)) {
            val s=known().copy(values=known().values+(1 to chip))
            assertTrue(DspEq.valid(s,15,intArrayOf(35,20000)))
            assertTrue(DspEq.valid(s,16,intArrayOf(0,7)));assertTrue(DspEq.valid(s,16,intArrayOf(35,80)))
            assertFalse(DspEq.valid(s,16,intArrayOf(36,40)));assertFalse(DspEq.valid(s,16,intArrayOf(0,81)))
            assertFalse(DspEq.valid(s.copy(q=emptyMap()),15,intArrayOf(0,20)))
            assertFalse(DspEq.valid(s.apply(37,intArrayOf(1)),16,intArrayOf(0,40)))
        }
        for(chip in listOf(7))assertFalse(DspEq.supported(known().copy(values=mapOf(1 to chip))))
    }
    @Test fun du561AndC7738SlotsRequireCapabilityAndEqResetDoesNotAuthorizeOtherGroups() {
        for(chip in listOf(12,13)) {
            val s=known().copy(values=known().values+(1 to chip))
            assertTrue(DspEq.supported(s));assertEquals(listOf(0,9,10,11,12,13),DspEq.slots(s))
            assertTrue(DspEq.valid(s,73,intArrayOf(0)));assertTrue(DspEq.valid(s,24,intArrayOf(1)))
            assertTrue(DspEq.slots(s.copy(values=s.values-74)).isEmpty())
            assertFalse(DspEq.valid(s,24,intArrayOf(0)));assertFalse(DspEq.valid(s,24,intArrayOf(3)))
            assertFalse(DspEffects.valid(s,24,intArrayOf(3)))
        }
    }
    @Test fun c7738FcHasDirectParametersAndItsOwnStandardDefaults() {
        val s=known().copy(values=known().values+(1 to 14))
        assertTrue(DspEq.valid(s,15,intArrayOf(35,20000)));assertTrue(DspEq.valid(s,16,intArrayOf(0,7)))
        assertTrue(DspEq.valid(s,16,intArrayOf(35,80)));assertFalse(DspEq.valid(s,16,intArrayOf(36,50)))
        assertEquals(20,s.eqMaximum);assertEquals(50,DspEq.defaultQ(14));assertEquals(36,DspEq.defaultCenters(14).size)
        assertEquals(44,DspEq.defaultCenters(14)[4]);assertEquals(270,DspEq.defaultCenters(14)[13]);assertEquals(350,DspEq.defaultCenters(14)[14])
        assertTrue(DspEq.valid(s,73,intArrayOf(9)));assertTrue(DspEq.valid(s,24,intArrayOf(1)))
        assertFalse(DspEq.valid(s,24,intArrayOf(0)));assertFalse(DspEffects.valid(s,24,intArrayOf(5)))
        assertFalse(DspEq.valid(s.copy(q=emptyMap()),16,intArrayOf(0,50)))
        assertFalse(DspEq.valid(s.apply(1,intArrayOf(15)),16,intArrayOf(0,50)))
    }
    @Test fun newerDu561ProfilesExposeAppliedQAndStorageWithoutEchoOnlyFrequencyWrites() {
        for(chip in listOf(17,18)) {
            val s=known().copy(values=known().values+(1 to chip))
            assertTrue(DspEq.editable(s,35));assertTrue(DspEq.valid(s,16,intArrayOf(35,80)))
            assertFalse(DspEq.valid(s,15,intArrayOf(0,24)));assertTrue(DspEq.frequencies(s,0).isEmpty())
            assertTrue(DspEq.valid(s,73,intArrayOf(9)));assertTrue(DspEq.valid(s,24,intArrayOf(1)))
            assertFalse(DspEq.valid(s,24,intArrayOf(0)));assertFalse(DspEffects.valid(s,24,intArrayOf(4)))
            assertFalse(DspEq.valid(s.copy(q=emptyMap()),16,intArrayOf(0,40)))
            assertFalse(DspEq.valid(s.apply(1,intArrayOf(15)),16,intArrayOf(0,40)))
        }
    }
    @Test fun c7739AppliesFrequencyAndQWithItsOwnFourPointSevenDefault() {
        val s=known().copy(values=known().values+(1 to 16))
        assertTrue(DspEq.valid(s,15,intArrayOf(35,20000)));assertTrue(DspEq.valid(s,16,intArrayOf(0,7)))
        assertFalse(DspEq.valid(s,16,intArrayOf(36,47)));assertFalse(DspEq.valid(s,16,intArrayOf(0,81)))
        assertEquals(20,s.eqMaximum);assertEquals(47,DspEq.defaultQ(16));assertEquals(44,DspEq.defaultCenters(16)[4])
        assertTrue(DspEq.valid(s,73,intArrayOf(9)));assertTrue(DspEq.valid(s,24,intArrayOf(1)))
        assertFalse(DspEffects.valid(s,24,intArrayOf(5)));assertFalse(DspEq.valid(s.copy(q=emptyMap()),15,intArrayOf(0,20)))
    }
    @Test fun profileFifteenUsesTheSharedNorTdmInterfaceAndItsOwnStandardTable() {
        val s=known().copy(values=known().values+(1 to 15))
        assertEquals(20,s.eqMaximum);assertEquals(32,DspEq.defaultQ(15));assertEquals(36,DspEq.defaultCenters(15).size)
        assertEquals(44,DspEq.defaultCenters(15)[4]);assertEquals(1260,DspEq.defaultCenters(15)[21]);assertEquals(1540,DspEq.defaultCenters(15)[22])
        assertTrue(DspEq.valid(s,15,intArrayOf(35,20000)));assertTrue(DspEq.valid(s,16,intArrayOf(0,7)))
        assertFalse(DspEq.valid(s,16,intArrayOf(36,32)));assertTrue(DspEq.valid(s,73,intArrayOf(9)))
        assertTrue(DspEq.valid(s,24,intArrayOf(1)));assertFalse(DspEffects.valid(s,24,intArrayOf(4)))
        assertFalse(DspEq.valid(s.copy(q=emptyMap()),16,intArrayOf(0,32)))
    }
    @Test fun multiCustomSaveNeedsReportedPendingChangesButRecallRemainsAvailable() {
        val clean=known().copy(values=known().values+(72 to 0))
        assertEquals(listOf(0,9,10,11,12,13),DspEq.slots(clean));assertTrue(DspEq.saveSlots(clean).isEmpty())
        assertFalse(DspEq.valid(clean,73,intArrayOf(9)));assertTrue(DspEq.valid(known(),73,intArrayOf(9)))
        val single=clean.copy(values=clean.values+(74 to 0))
        assertEquals(listOf(0),DspEq.saveSlots(single));assertTrue(DspEq.valid(single,73,intArrayOf(0)))
        assertEquals(DspEq.slots(clean),DspEq.slots(clean.copy(values=clean.values-72)))
        assertTrue(DspEq.saveSlots(clean.copy(values=clean.values-72)).isEmpty())
        assertTrue(DspEq.valid(single.copy(values=single.values-72),73,intArrayOf(0)))
        assertTrue(DspEq.isCustomSlot(9));assertFalse(DspEq.isCustomSlot(1))
        assertFalse(DspEq.valid(single,73,intArrayOf(9)))
    }
    private fun known()=HeadunitState(connected=true,values=mapOf(1 to 11,37 to 0,10 to 0,72 to 1,74 to 1),eq=mapOf(0 to 10,35 to 10),frequencies=mapOf(0 to 63,35 to 20000),q=mapOf(0 to 40,35 to 40))
    @Test fun editsRequireActualBandsAndConfirmedQOnVerifiedCoefficientProfile() {
        val s=known()
        assertTrue(DspEq.valid(s,15,intArrayOf(0,20)));assertTrue(DspEq.valid(s,16,intArrayOf(35,80)))
        assertFalse(DspEq.valid(s,16,intArrayOf(1,40)));assertFalse(DspEq.valid(s,16,intArrayOf(36,40)))
        assertFalse(DspEq.valid(s.copy(q=emptyMap()),16,intArrayOf(0,40)))
        assertFalse(DspEq.valid(s.copy(values=s.values+(1 to 7)),15,intArrayOf(0,20)))
        assertFalse(DspEq.valid(s.copy(connected=false),24,intArrayOf(1)))
    }
    @Test fun frequencyChoicesUseCapturedCentersAndPreserveConfirmedNonstandardValue() {
        val s=known();val choices=DspEq.frequencies(s,0)
        assertEquals(36,DspEq.centers.size);assertTrue(63 in choices);assertTrue(20000 in choices)
        assertFalse(DspEq.valid(s,15,intArrayOf(0,0)));assertFalse(DspEq.valid(s,15,intArrayOf(0,30000)))
        assertFalse(DspEq.valid(s,15,intArrayOf(0,1234)))
    }
    @Test fun decimalQDoesNotRoundOrAcceptOutOfRangeValues() {
        assertEquals(7,DspEq.q("0.7"));assertEquals(80,DspEq.q("8.0"));assertEquals(40,DspEq.q("4"))
        for(value in listOf("0.6","8.1","0.75","NaN","Infinity","1e100",""))assertNull(value,DspEq.q(value))
        assertFalse(DspEq.valid(known(),16,intArrayOf(0,6)));assertFalse(DspEq.valid(known(),16,intArrayOf(0,81)))
    }
    @Test fun savedSlotsFollowConfirmedCapabilityAndFullResetUsesExactPayload() {
        val s=known();assertEquals(listOf(0,9,10,11,12,13),DspEq.slots(s))
        assertEquals(listOf(0),DspEq.slots(s.copy(values=s.values+(74 to 0))))
        assertTrue(DspEq.slots(s.copy(values=s.values-74)).isEmpty())
        assertFalse(DspEq.valid(s,73,intArrayOf(14)));assertTrue(DspEq.valid(s,73,intArrayOf(13)))
        assertFalse(DspEq.valid(s,24,intArrayOf(0)));assertFalse(DspEq.valid(s,24,intArrayOf(1,0)))
        assertTrue(DspEq.valid(s,24,intArrayOf(1)))
    }
    @Test fun chipAndEqTypeChangesRetireParameterFeedbackUntilReplayed() {
        val s=known()
        val changed=s.apply(1,intArrayOf(7))
        assertTrue(changed.q.isEmpty());assertTrue(changed.eq.isEmpty());assertTrue(changed.frequencies.isEmpty())
        assertTrue(s.apply(37,intArrayOf(1)).q.isEmpty())
        assertEquals(s,s.apply(37,intArrayOf(0)))
        assertEquals(70,s.apply(20,intArrayOf(0,70)).q[0])
        assertEquals(s,s.apply(20,intArrayOf(48,70)))
    }
}
