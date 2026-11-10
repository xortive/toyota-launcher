package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class RadioAutostoreTest {
    private val fm=RadioRange(8750,10800,10)
    private val ranges=intArrayOf(10800,8750,10,1710,530,10,7400,6500,10)
    @Test fun command33ControlsFormatIncludingUnsupportedLegacyResult() {
        for(status in listOf(1,-1))assertEquals(8750,RadioAutostore.decode(true,status,shortArrayOf(875),shortArrayOf(50),fm).single().frequency)
        assertEquals(8750,RadioAutostore.decode(true,0,shortArrayOf(8750),shortArrayOf(50),fm).single().frequency)
        assertTrue(RadioAutostore.decode(true,1,shortArrayOf(8750),shortArrayOf(50),fm).isEmpty())
        assertEquals(8750,RadioAutostore.decode(true,0,shortArrayOf(875),shortArrayOf(50),fm).single().frequency)
    }
    @Test fun malformedStrengthDataFailsRatherThanGuessingRanking() {
        assertThrows(IllegalArgumentException::class.java) { RadioAutostore.decode(true,0,shortArrayOf(8750),shortArrayOf(),fm) }
    }
    @Test fun validatesRegionSpacingAndKeepsStrongestDuplicateWithSignedRssi() {
        val result=RadioAutostore.decode(true,0,shortArrayOf(8750,8750,8751,8000,9000),shortArrayOf(-70,-30,100,100,-50),fm)
        assertEquals(listOf(RadioScanStation(8750,-30),RadioScanStation(9000,-50)),result)
    }
    @Test fun amNeverUsesFmFrequencyScaling() {
        val range=RadioRange(530,1710,10)
        assertEquals(530,RadioAutostore.decode(false,-1,shortArrayOf(530),shortArrayOf(80),range).single().frequency)
    }
    @Test fun supportsEighteenFmAndTwelveAmPresetsWithConfiguredOrdering() {
        val stations=(0..29).map { RadioScanStation(8750+it*10,it) }
        val strength=RadioAutostore.select(stations,18,RadioScanOrder.STRENGTH)
        val frequency=RadioAutostore.select(stations,18,RadioScanOrder.FREQUENCY)
        assertEquals(18,strength.size); assertEquals(9040,strength.first().frequency)
        assertEquals(8750,frequency.first().frequency)
        assertEquals((65536..65553).toList(),RadioAutostore.slots(true,0,ranges,fm))
        assertEquals((0..11).toList(),RadioAutostore.slots(false,0,ranges,RadioRange(530,1710,10)))
    }
    @Test fun oirtAndOrdinaryFmBanksCannotOverwriteEachOther() {
        assertEquals((65536..65541).toList(),RadioAutostore.slots(true,3,ranges,RadioRange(6500,7400,10)))
        assertEquals((65542..65553).toList(),RadioAutostore.slots(true,3,ranges,fm))
    }
    @Test fun emptyOrInvalidRangeCannotAuthorizeReplacingPresets() {
        assertTrue(RadioAutostore.slots(true,0,intArrayOf(),fm).isEmpty())
        assertTrue(RadioAutostore.slots(true,0,ranges,RadioRange(7600,9000,10)).isEmpty())
        assertNull(RadioAutostore.plan(emptyList(),(65536..65553).toList(),fm,RadioScanOrder.STRENGTH))
    }
    @Test fun factoryDefaultPaddingAndOppositeFamilyCoexistenceAreExplicit() {
        val plan=RadioAutostore.plan(listOf(RadioScanStation(9000,70)),(65536..65553).toList(),fm,RadioScanOrder.STRENGTH)!!
        assertEquals(18,plan.presets.size); assertEquals(9000,plan.presets[65536]); assertEquals(8750,plan.presets[65553])
        val combined=mapOf(0 to 600,6 to 800,65536 to 9800)+plan.presets
        assertEquals(600,combined[0]); assertEquals(800,combined[6])
    }
    @Test fun sourceLossCancellationBandAndRegionChangesRetireScanResult() {
        val lease=RadioScanLease(7,65536,fm)
        assertTrue(lease.current(7,65536,fm,true))
        assertFalse(lease.current(8,65536,fm,true)); assertFalse(lease.current(7,65536,fm,false))
        assertFalse(lease.current(7,65537,fm,true)); assertFalse(lease.current(7,65536,RadioRange(7600,9000,10),true))
        assertFalse(RadioScanLease(7,65536,fm,3).current(7,65536,fm,true,2))
    }
}
