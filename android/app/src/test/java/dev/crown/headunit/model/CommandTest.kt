package dev.crown.headunit.model

import org.junit.Assert.*
import org.junit.Test

class CommandTest {
    private val isState=VehicleState.demo().copy(profileId=3080631)
    @Test fun temperatureCommandsPairPressReleaseAndRespectRhd() {
        val cases=listOf(
            Triple(false,false,2 to 3), Triple(false,true,4 to 5),
            Triple(true,false,4 to 5), Triple(true,true,2 to 3)
        )
        for ((reverse,passenger,keys) in cases) {
            for ((delta,key) in listOf(-1 to keys.first,1 to keys.second)) {
                val command=FytCommands.action(isState,VehicleAction.TemperatureStep(passenger,delta),reverse)!!
                assertEquals(0,command.command)
                assertArrayEquals(intArrayOf(key,1),command.values)
                assertArrayEquals(intArrayOf(key,0),command.release)
            }
        }
        assertNull(FytCommands.action(isState.copy(passenger=Temperature.Low),VehicleAction.TemperatureStep(true,-1),false))
        assertNull(FytCommands.action(isState.copy(driver=Temperature.High),VehicleAction.TemperatureStep(false,1),false))
    }
    @Test fun dualUsesVehicleToggleWithUnequalSetpoints() {
        val state=isState.copy(driver=Temperature.Numeric(235),passenger=Temperature.Numeric(205))
        for (dual in listOf(false,true)) {
            val command=FytCommands.action(state.copy(dual=dual),VehicleAction.Toggle(ToggleControl.DUAL),false)!!
            assertEquals(0,command.command)
            assertArrayEquals(intArrayOf(16,1),command.values)
            assertArrayEquals(intArrayOf(16,0),command.release)
        }
    }
    @Test fun directModeIsOnlySentThroughTheAlphardDriver() {
        val action=VehicleAction.SelectAirflow(Airflow.FACE)
        assertNull(FytCommands.action(isState,action,false))
        val direct=FytCommands.action(isState.copy(profileId=4129223),action,false)!!
        assertEquals(33,direct.command)
        assertArrayEquals(intArrayOf(26,1),direct.values)
        assertArrayEquals(intArrayOf(26,0),direct.release)
        assertNull(FytCommands.action(isState.copy(profileId=4129223),VehicleAction.Toggle(ToggleControl.AC),false))
    }
    @Test fun unknownProfilesCannotReuseUnrelatedKeyNumbers() {
        assertNull(FytCommands.action(isState.copy(profileId=12345),VehicleAction.Toggle(ToggleControl.AC),false))
    }
    @Test fun invalidAmplifierFeedbackCannotCreateWrites() {
        val invalid=FytFeedback().apply(isState,142,intArrayOf(255))
        assertNull(FytCommands.action(invalid,VehicleAction.AmplifierStep(AmpSetting.VOLUME,-1),false))
        val explicit=FytCommands.action(invalid,VehicleAction.SetAmplifier(AmpSetting.VOLUME,40),false)!!
        assertArrayEquals(intArrayOf(7,40),explicit.values)
        assertThrows(IllegalArgumentException::class.java) { FytCommands.amplifier(AmpSetting.VOLUME,255) }
        assertArrayEquals(intArrayOf(3,8),FytCommands.action(isState,VehicleAction.Asl(true),false)!!.values)
        assertArrayEquals(intArrayOf(3,1),FytCommands.action(isState,VehicleAction.Asl(false),false)!!.values)
    }
    @Test fun amplifierVolumeRangeQuietStopAndInvertedDirection() {
        assertThrows(IllegalArgumentException::class.java) { FytCommands.amplifier(AmpSetting.VOLUME,128) }
        assertThrows(IllegalArgumentException::class.java) { FytCommands.amplifier(AmpSetting.VOLUME,-1) }
        val s=isState.copy(amplifier=isState.amplifier+(AmpSetting.VOLUME to AmpValue(30,30)))
        assertArrayEquals(intArrayOf(7,31),FytCommands.action(s,VehicleAction.AmplifierStep(AmpSetting.VOLUME,-1),false)!!.values)
        assertArrayEquals(intArrayOf(7,29),FytCommands.action(s,VehicleAction.AmplifierStep(AmpSetting.VOLUME,1),false)!!.values)
        assertEquals(39,AmpValue(40,40).adjusted(1,AmpSetting.VOLUME))
        assertEquals(40,AmpValue(40,40).adjusted(-1,AmpSetting.VOLUME))
        assertEquals(126,AmpValue(127,127).adjusted(1,AmpSetting.VOLUME))
        assertEquals(127,AmpValue(127,127).adjusted(-1,AmpSetting.VOLUME))
        assertEquals(0,AmpValue(0,0).adjusted(1,AmpSetting.VOLUME))
    }
    @Test fun fanSelectionWaitsForEachConfirmedStep() {
        val f=FanSelection()
        assertEquals(10,f.start(1,4)); assertNull(f.feedback(1))
        assertEquals(10,f.feedback(2)); assertNull(f.feedback(2))
        assertEquals(10,f.feedback(3)); assertNull(f.feedback(4)); assertNull(f.target)
        assertEquals(9,f.start(7,5)); assertEquals(9,f.feedback(6)); assertNull(f.feedback(5)); assertNull(f.target)
    }
    @Test fun fanSelectionStopsForUnexpectedFeedbackOrMissingState() {
        val f=FanSelection()
        assertNull(f.start(null,3))
        f.start(1,5); assertNull(f.feedback(4)); assertNull(f.target)
        f.start(1,5); assertNull(f.feedback(255)); assertNull(f.target)
        f.start(1,5); f.cancel(); assertNull(f.feedback(2))
        assertThrows(IllegalArgumentException::class.java) { f.start(1,8) }
    }
    @Test fun crownHighFanSkipsUnsupportedLevels() {
        val f=FanSelection()
        assertEquals(10,f.start(4,7)); assertNull(f.feedback(7)); assertNull(f.target)
        assertEquals(9,f.start(7,3)); assertEquals(9,f.feedback(4))
        assertNull(f.feedback(4)); assertNull(f.feedback(3)); assertNull(f.target)
    }
}

class AirflowSelectionTest {
    @Test fun wrapsAndWaitsForConfirmedFeedback() {
        val selection = AirflowSelection()
        assertTrue(selection.start(Airflow.FACE_FEET, Airflow.FACE))
        assertFalse(selection.feedback(Airflow.FACE_FEET))
        assertFalse(selection.feedback(null))
        assertTrue(selection.feedback(Airflow.FEET))
        assertFalse(selection.feedback(Airflow.FEET))
        assertTrue(selection.feedback(Airflow.FEET_WINDSHIELD))
        assertFalse(selection.feedback(Airflow.FACE))
        assertNull(selection.target)
    }
    @Test fun stopsForUnexpectedChangesAndDoesNotWriteWithoutKnownMode() {
        val selection = AirflowSelection()
        assertFalse(selection.start(null, Airflow.FEET))
        assertFalse(selection.start(Airflow.FEET, Airflow.FEET))
        assertTrue(selection.start(Airflow.FACE, Airflow.FEET))
        assertFalse(selection.feedback(Airflow.FEET_WINDSHIELD))
        assertNull(selection.target)
        assertTrue(selection.start(Airflow.FEET_WINDSHIELD, Airflow.FACE))
        assertFalse(selection.feedback(Airflow.FACE))
        assertNull(selection.target)
    }
}
