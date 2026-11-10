package dev.crown.headunit.media

import dev.crown.headunit.model.PhoneAction
import org.junit.Assert.*
import org.junit.Test

class EmulatorMediaTest {
    @Test fun callLifecycleAndMuteAreInteractive() {
        val mock=EmulatorMedia()
        mock.scenario(EmulatorMedia.Scenario.INCOMING)
        assertTrue(mock.bluetooth.phone.ringing)
        mock.phone(PhoneAction.ANSWER); mock.tick()
        assertEquals(5,mock.bluetooth.phone.phase)
        assertEquals(1000,mock.bluetooth.phone.elapsedMillis)
        mock.phone(PhoneAction.MUTE); assertEquals(true,mock.bluetooth.phone.muted)
        mock.phone(PhoneAction.AUDIO); assertEquals(0,mock.bluetooth.phone.hfp)
        mock.phone(PhoneAction.END); assertFalse(mock.bluetooth.phone.active)
        mock.bt(7,text="5550107777"); mock.connectCall()
        assertEquals("5550107777",mock.bluetooth.phone.number)
    }
    @Test fun pairingDisconnectAndPlaybackChangeState() {
        val mock=EmulatorMedia()
        val original=mock.bluetooth.title
        mock.bt(1); assertNotEquals(original,mock.bluetooth.title)
        mock.bt(3); assertFalse(mock.bluetooth.playing)
        mock.bt(27); assertTrue(mock.bluetooth.playing)
        mock.bt(13); assertFalse(mock.bluetooth.linked); assertFalse(mock.bluetooth.musicConnected)
        mock.bt(20,intArrayOf(1)); assertTrue(mock.bluetooth.devices.containsKey(EmulatorMedia.DISCOVERED))
        mock.bt(24,text=EmulatorMedia.DISCOVERED)
        assertTrue(mock.bluetooth.linked); assertTrue(mock.bluetooth.devices.getValue(EmulatorMedia.DISCOVERED).paired)
        mock.bt(40,text=EmulatorMedia.DISCOVERED)
        assertFalse(mock.bluetooth.linked); assertFalse(mock.bluetooth.devices.containsKey(EmulatorMedia.DISCOVERED))
    }
    @Test fun radioTuningPresetsAndSettingsUseRealCommandShapes() {
        val mock=EmulatorMedia()
        mock.radio(3,intArrayOf()); assertEquals(10120,mock.radio.frequency)
        mock.radio(13,intArrayOf(65536,9750)); assertEquals(9750,mock.radio.frequency)
        mock.radio(8,intArrayOf(65536)); mock.radio(3,intArrayOf()); mock.radio(7,intArrayOf(65536))
        assertEquals(9750,mock.radio.frequency)
        mock.radio(16,intArrayOf(0)); assertEquals(0,mock.radio.values[15])
        mock.radio(11,intArrayOf(0)); assertEquals(false,mock.radio.fm)
        mock.radio(13,intArrayOf(0,1710)); mock.radio(3,intArrayOf()); assertEquals(530,mock.radio.frequency)
        mock.radio(10,intArrayOf()); assertEquals(6,mock.radio.presets.keys.count { it in 0..5 })
    }
    @Test fun scenariosHaveDistinctConnectionAndProjectionStates() {
        val mock=EmulatorMedia()
        mock.scenario(EmulatorMedia.Scenario.DISCONNECTED)
        assertFalse(mock.bluetooth.linked); assertFalse(mock.bluetooth.musicConnected)
        mock.scenario(EmulatorMedia.Scenario.ANDROID_AUTO); assertTrue(mock.projectionConnected)
        mock.projection(false); assertFalse(mock.projectionConnected)
        mock.sync(false); assertTrue(mock.bluetooth.contacts.isNotEmpty()); assertTrue(mock.bluetooth.recents.isNotEmpty())
    }
    @Test fun waitingSwapMergeAndSeparateHangPathsPreserveTheRemainingCall() {
        val mock=EmulatorMedia(); mock.scenario(EmulatorMedia.Scenario.WAITING)
        mock.phone(PhoneAction.ANSWER); assertEquals(4,mock.bluetooth.phone.phase)
        mock.phone(PhoneAction.SWAP); assertEquals(5,mock.bluetooth.phone.phase); assertEquals("5550104020",mock.bluetooth.phone.number)
        mock.phone(PhoneAction.MUTE); assertTrue(mock.bluetooth.phone.muted==true)
        mock.phone(PhoneAction.AUDIO); assertEquals(0,mock.bluetooth.phone.hfp)
        mock.phone(PhoneAction.MERGE); assertEquals(7,mock.bluetooth.phone.phase)
        mock.phone(PhoneAction.END); assertFalse(mock.bluetooth.phone.active)
        mock.scenario(EmulatorMedia.Scenario.HELD); mock.phone(PhoneAction.END_CURRENT)
        assertEquals("5550104020",mock.bluetooth.phone.number); assertTrue(mock.bluetooth.phone.active); assertFalse(mock.bluetooth.phone.multiCall)
        mock.scenario(EmulatorMedia.Scenario.WAITING); mock.phone(PhoneAction.END_HELD)
        assertEquals("5550102040",mock.bluetooth.phone.number); assertTrue(mock.bluetooth.phone.active); assertFalse(mock.bluetooth.phone.multiCall)
    }
    @Test fun autostorePreviewSpansAllFamilyBanksAndPreservesTheOtherFamily() {
        val mock=EmulatorMedia(); val am=mock.radio.presets.filterKeys { it in 0..11 }
        mock.radio(10,intArrayOf()); assertEquals(18,mock.radio.presets.keys.count { it in 65536..65553 })
        assertEquals(am,mock.radio.presets.filterKeys { it in 0..11 })
        val fm=mock.radio.presets.filterKeys { it in 65536..65553 }
        mock.radio(11,intArrayOf(0)); mock.radio(10,intArrayOf())
        assertEquals(12,mock.radio.presets.keys.count { it in 0..11 }); assertEquals(fm,mock.radio.presets.filterKeys { it in 65536..65553 })
    }
}
