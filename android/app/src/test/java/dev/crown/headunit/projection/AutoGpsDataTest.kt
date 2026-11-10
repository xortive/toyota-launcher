package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class AutoGpsDataTest {
    @Test fun onlyAvailableGpsAndNightModeAreAdvertised() {
        assertArrayEquals(intArrayOf(1,10,21),AutoGpsData.supported(true,true))
        for(pair in listOf(false to true,true to false,false to false))assertArrayEquals(intArrayOf(10),AutoGpsData.supported(pair.first,pair.second))
        assertFalse(13 in AutoGpsData.supported(true,true))
    }
    @Test fun fixesMustBeRealFiniteBoundedAndFresh() {
        assertTrue(AutoGpsData.fix(0.0,0.0,1,1,false))
        assertTrue(AutoGpsData.fix(-90.0,180.0,1,10_000_000_001,false))
        assertFalse(AutoGpsData.fix(0.0,0.0,1,10_000_000_002,false))
        assertFalse(AutoGpsData.fix(0.0,0.0,2,1,false));assertFalse(AutoGpsData.fix(0.0,0.0,0,1,false))
        assertFalse(AutoGpsData.fix(0.0,0.0,1,1,true))
        for(lat in listOf(Double.NaN,Double.POSITIVE_INFINITY,90.01,-90.01))assertFalse(AutoGpsData.fix(lat,0.0,1,1,false))
        for(lon in listOf(Double.NaN,Double.NEGATIVE_INFINITY,180.01,-180.01))assertFalse(AutoGpsData.fix(0.0,lon,1,1,false))
    }
    @Test fun eachSatelliteHasItsOwnAlignedSlot() {
        val batch=AutoGpsSatellites.from(sequenceOf(AutoGpsSatellite(1,30f,true,10f,20f),AutoGpsSatellite(2,40f,false,120f,50f)))
        assertEquals(2,batch.count);assertEquals(1,batch.usedCount)
        assertArrayEquals(intArrayOf(1,2),batch.prns);assertArrayEquals(floatArrayOf(30f,40f),batch.snrs,0f)
        assertArrayEquals(booleanArrayOf(true,false),batch.used);assertArrayEquals(floatArrayOf(10f,120f),batch.azimuths,0f)
        assertArrayEquals(floatArrayOf(20f,50f),batch.elevations,0f)
    }
    @Test fun invalidOrDuplicateSatelliteEntriesCannotCorruptParallelArrays() {
        val valid=AutoGpsSatellite(1,30f,true,10f,20f)
        val batch=AutoGpsSatellites.from(sequenceOf(valid,valid.copy(prn=0),valid.copy(snr=Float.NaN),valid.copy(azimuth=360f),valid.copy(elevation=100f),valid.copy(used=false)))
        assertEquals(1,batch.count);assertEquals(1,batch.usedCount)
        val empty=AutoGpsSatellites.from(emptySequence());assertEquals(0,empty.count);assertEquals(0,empty.usedCount)
    }
}
