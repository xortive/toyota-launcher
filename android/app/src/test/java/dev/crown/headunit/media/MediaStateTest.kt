package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class MediaStateTest {
    @Test fun phoneStatusReadsFytStringLevelsWithoutInventingPercentages() {
        val s=BluetoothState().apply(44,null,arrayOf("4")).apply(45,intArrayOf(3),null)
        assertEquals(4,s.batteryLevel);assertEquals(3,s.signalLevel)
        assertEquals(0,s.apply(45,null,arrayOf("0")).signalLevel)
        assertNull(s.apply(44,null,arrayOf("unknown")).batteryLevel)
        assertNull(s.apply(45,intArrayOf(99),null).signalLevel)
    }

    @Test fun tuningAwayOrChangingBandsClearsTheSelectedPreset() {
        val selected=RadioState(values=mapOf(0 to 65536,1 to 10170,3 to 65536),presets=mapOf(65536 to 10170))
        assertEquals(65536,selected.apply(1,intArrayOf(10170),null).values[3])
        assertNull(selected.apply(1,intArrayOf(10175),null).values[3])
        assertNull(selected.apply(0,intArrayOf(65537),null).values[3])
    }
    @Test fun sensitivityDefaultsComeFromTheHeadunit() {
        val s=RadioSensitivity.parse("18 0 100 22 0 100")
        assertEquals(18,s.fm); assertEquals(22,s.am)
        assertEquals(RadioSensitivity(),RadioSensitivity.parse("22 30 100 22 0 100"))
        assertEquals(RadioSensitivity(),RadioSensitivity.parse("bad"))
    }
    @Test fun nativeSeekResultsStayWithinTheActiveBand() {
        val fm=RadioState(minimum=8750,maximum=10800)
        assertEquals(10170,fm.nativeFrequency(101.7f)); assertNull(fm.nativeFrequency(-1f)); assertNull(fm.nativeFrequency(Float.NaN))
        val am=RadioState(minimum=522,maximum=1620)
        assertEquals(999,am.nativeFrequency(999f)); assertNull(am.nativeFrequency(101.7f))
    }
    @Test fun amTuningUsesWholeKilohertzAndItsOwnStep() {
        val s=RadioState().apply(0,intArrayOf(0),null).apply(16,intArrayOf(522,1620,9,122),null)
        assertEquals(999,s.directFrequency("999")); assertNull(s.directFrequency("1000")); assertNull(s.directFrequency("999.5"))
    }
    @Test fun radioPresetsUseBandSpecificAddresses() {
        var s=RadioState().apply(0,intArrayOf(65537),null)
        s=s.apply(4,intArrayOf(65542,10170),null).apply(4,intArrayOf(6,810),null)
        assertEquals(65542,s.presetOffset)
        assertEquals(10170,s.presets[65542]); assertEquals(810,s.presets[6])
        s=s.apply(0,intArrayOf(1),null)
        assertEquals(6,s.presetOffset)
        assertEquals("810",s.formatFrequency(s.presets[6]))
    }
    @Test fun directTuneUsesReportedRangeAndSpacing() {
        val s=RadioState().apply(0,intArrayOf(65536),null).apply(16,intArrayOf(8750,10790,20,102),null)
        assertEquals(10170,s.directFrequency("101.7"))
        assertNull(s.directFrequency("101.8")); assertNull(s.directFrequency("108"))
        assertNull(s.directFrequency("NaN")); assertNull(s.directFrequency("101.701"))
        assertNull(RadioState().directFrequency("101.7"))
        assertEquals("101.70",s.formatFrequency(10170))
    }
    @Test fun malformedFeedbackDoesNotInventValuesOrPresets() {
        val s=RadioState().apply(4,intArrayOf(65554,9999),null).apply(16,intArrayOf(9000,7600,0,1),null)
        assertTrue(s.presets.isEmpty()); assertNull(s.minimum); assertEquals("—",s.formatFrequency())
    }
    @Test fun devicesMergeDiscoveryAndPairedIdentityWithoutNamesAsKeys() {
        var s=BluetoothState().apply(24,intArrayOf(0),arrayOf("aa:bb:cc:dd:ee:ff","Phone"))
        s=s.apply(5,intArrayOf(0),arrayOf("AA:BB:CC:DD:EE:FF","Phone"))
            .apply(24,intArrayOf(0),arrayOf("00:11:22:33:44:55","Phone"))
        assertEquals(2,s.devices.size); assertTrue(s.devices.getValue("AA:BB:CC:DD:EE:FF").paired)
        assertFalse(s.devices.getValue("00:11:22:33:44:55").paired)
        assertEquals(s,s.apply(5,intArrayOf(0),arrayOf("bad","Phone")))
    }
    @Test fun bluetoothCallsUseActiveNumberAndInstalledMuteCallback() {
        val s=BluetoothState().apply(8,null,arrayOf("held","active"))
            .apply(9,intArrayOf(4),null).apply(42,intArrayOf(1),null)
        assertEquals("active",s.phone.number); assertTrue(s.phone.ringing); assertTrue(s.phone.muted==true)
    }
    @Test fun connectionCannotStealRadioAndCallCompletionRestoresSelection() {
        val policy=AudioPolicy(AudioSource.RADIO)
        assertFalse(policy.projectionMayTakeAudio())
        assertNull(policy.call(true)); assertFalse(policy.select(AudioSource.CARPLAY))
        assertEquals(AudioSource.RADIO,policy.call(false)); assertEquals(AudioSource.RADIO,policy.selected)
        assertNull(policy.call(false))
        assertTrue(policy.select(AudioSource.CARPLAY)); assertTrue(policy.projectionMayTakeAudio())
        assertTrue(policy.select(AudioSource.BLUETOOTH)); assertFalse(policy.projectionMayTakeAudio())
    }
}
