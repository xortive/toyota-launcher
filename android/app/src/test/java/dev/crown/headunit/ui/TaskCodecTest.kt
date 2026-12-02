package dev.crown.headunit.ui

import dev.crown.headunit.headunit.DspEffects
import dev.crown.headunit.projection.WifiRegions
import org.junit.Assert.*
import org.junit.Test

/** Saved action screens keep an action name plus string arguments; these tests pin that format. */
class TaskCodecTest {
    private fun <T:Task> roundTrip(task:T,decode:(String,List<String>)->Task?) {
        val screen=task.screen("Title")
        assertEquals(task.action,screen.action)
        assertEquals(task,decode(screen.action,screen.args))
    }
    @Test fun everyTaskDecodesFromItsOwnSavedForm() {
        listOf(RadioTask.Band,RadioTask.Autostore,RadioTask.Tune,RadioTask.Region,RadioTask.RegionConfirm(4),RadioTask.Sensitivity(false),
            RadioTask.Sensitivity(true),RadioTask.Programme,RadioTask.ScanOrder).forEach { roundTrip(it,RadioTask::decode) }
        listOf(PhoneTask.Device("AA:BB",true),PhoneTask.Device("AA:BB",false),PhoneTask.Delete("AA:BB"),PhoneTask.Dial("+81 3 1234","AA:BB"),
            PhoneTask.ContactEntry("AA:BB","Hanako","090"),PhoneTask.SpeedAssign("AA:BB","Hanako","090"),PhoneTask.SpeedContact("AA:BB",3,"090"),
            PhoneTask.SyncPolicy("AA:BB"),PhoneTask.Power(true,12),PhoneTask.Power(false,0),PhoneTask.Name,PhoneTask.Pin,PhoneTask.Microphone,
            PhoneTask.Ring,PhoneTask.Associate).forEach { roundTrip(it,PhoneTask::decode) }
        listOf(DspTask.EqBand(7,listOf(0,3,35)),DspTask.EqDetail(7,3),DspTask.EqFrequency(7,3,listOf(100,120,140)),DspTask.EqQ(7,3),
            DspTask.EqSaveSlot(7,listOf(0,9,13)),DspTask.EqSave(7,9),DspTask.EqReset(7),DspTask.SoundPreset(7,listOf(0,1,2,9)),
            DspTask.FilterType(7,256),DspTask.Reset(7,4)).forEach { roundTrip(it,DspTask::decode) }
        listOf(LauncherTask.PreviewScenario,LauncherTask.WifiCountry).forEach { task -> roundTrip(task) { action,_ -> LauncherTask.decode(action) } }
    }
    @Test fun argumentsKeepTheirSavedPositions() {
        assertEquals(listOf("7","3","100","120"),DspTask.EqFrequency(7,3,listOf(100,120)).args)
        assertEquals(listOf("7","0","9"),DspTask.SoundPreset(7,listOf(0,9)).args)
        assertEquals(listOf("0","42"),PhoneTask.Power(false,42).args)
        assertEquals(listOf("090","AA:BB"),PhoneTask.Dial("090","AA:BB").args)
        assertEquals(listOf("AA:BB","Hanako","090"),PhoneTask.ContactEntry("AA:BB","Hanako","090").args)
        assertEquals(listOf("1"),RadioTask.Sensitivity(true).args)
        assertEquals(DspTask.EqQ(7,3),DspTask.decode("eq-q",listOf("7","3")))
        assertEquals(PhoneTask.Power(true,-1),PhoneTask.decode("phone-power",listOf("1","")))
    }
    @Test fun malformedOrForeignArgumentsAreRefused() {
        assertNull(DspTask.decode("eq-detail",listOf("not-a-revision","3")))
        assertNull(DspTask.decode("eq-detail",listOf("7")))
        assertNull(DspTask.decode("eq-save-slot",listOf("7","x")))
        assertNull(DspTask.decode("radio-band",listOf("7")))
        assertTrue(DspTask.owns("eq-detail") && DspTask.owns("dsp-reset") && DspTask.owns("sound-preset") && !DspTask.owns("phone-dial"))
        assertNull(PhoneTask.decode("phone-contact",listOf("AA:BB","Hanako")))
        assertNull(PhoneTask.decode("phone-speed-contact",listOf("AA:BB","slot","090")))
        assertNull(RadioTask.decode("radio-sensitivity",listOf("2")))
        assertNull(RadioTask.decode("phone-dial",emptyList()))
        assertNull(LauncherTask.decode("radio-band"))
    }
    @Test fun radioBandOptionsMapToFytBandValues() {
        assertEquals(listOf("FM1","FM2","FM3"),RadioTask.Band.options(am=false))
        val options=RadioTask.Band.options(am=true)
        assertEquals(listOf("FM1","FM2","FM3","AM1","AM2"),options)
        assertEquals(listOf(65536,65537,65538,0,1),options.indices.map { RadioTask.Band.value(it) })
        assertNull(RadioTask.Band.value(options.size))
        assertEquals(listOf(-1,-2,null),listOf(0,1,2).map { RadioTask.Sensitivity(true).step(it) })
        assertEquals(RadioTask.ScanOrder.options.size,RadioTask.ScanOrder.orders.size)
    }
    @Test fun eqOptionsMapToBandsFrequenciesAndPresetSlots() {
        val frequency=DspTask.decode("eq-frequency",listOf("7","3","100","120","140")) as DspTask.EqFrequency
        assertEquals(3,frequency.band); assertEquals(120,frequency.frequencies.getOrNull(1)); assertNull(frequency.frequencies.getOrNull(3))
        val preset=DspTask.decode("sound-preset",listOf("7","0","1","2","9","10")) as DspTask.SoundPreset
        assertEquals(listOf(0,1,2,9,10),preset.slots); assertEquals(9,preset.slots[3])
        assertEquals(DspTask.EqDetail.Setting.FREQUENCY,DspTask.EqDetail.setting(0,frequencyAvailable=true))
        assertEquals(DspTask.EqDetail.Setting.Q,DspTask.EqDetail.setting(1,frequencyAvailable=true))
        assertEquals(DspTask.EqDetail.Setting.Q,DspTask.EqDetail.setting(0,frequencyAvailable=false))
        assertNull(DspTask.EqDetail.setting(1,frequencyAvailable=false))
        assertEquals(DspEffects.filterTypeNames.keys.toList(),DspEffects.filterTypeNames.values.indices.map { DspTask.FilterType.type(it) })
    }
    @Test fun phoneContactOptionsMatchTheirChoices() {
        val options=PhoneTask.ContactEntry.options(favorite=true)
        assertEquals("Call",options[PhoneTask.ContactEntry.Choice.CALL.ordinal])
        assertEquals("Remove favorite",options[PhoneTask.ContactEntry.Choice.FAVORITE.ordinal])
        assertEquals("Add favorite",PhoneTask.ContactEntry.options(favorite=false)[PhoneTask.ContactEntry.Choice.FAVORITE.ordinal])
        assertEquals("Assign speed dial",options[PhoneTask.ContactEntry.Choice.SPEED_DIAL.ordinal])
        assertEquals(options.indices.map { PhoneTask.ContactEntry.Choice.entries[it] },options.indices.map { PhoneTask.ContactEntry.choice(it) })
        assertNull(PhoneTask.ContactEntry.choice(options.size))
        assertEquals((1..9).toList(),(0..8).map { PhoneTask.SpeedAssign.slot(it) })
        assertEquals("Clear slot",PhoneTask.SpeedContact.options[PhoneTask.SpeedContact.CLEAR])
        assertEquals(listOf("Disconnect","Delete"),PhoneTask.Device.options(paired=true,connected=true))
        assertEquals("Delete",PhoneTask.Device.options(paired=true,connected=false)[PhoneTask.Device.DELETE])
        assertTrue(PhoneTask.Associate.same(0)); assertFalse(PhoneTask.Associate.same(1))
        assertTrue(PhoneTask.Dial("090","AA:BB").blockedDuringCall); assertFalse(PhoneTask.Name.blockedDuringCall)
    }
    @Test fun wifiRegionOptionsMapToRegions() {
        val options=LauncherTask.WifiCountry.options
        assertEquals(WifiRegions.all.size,options.size)
        options.forEachIndexed { index,name -> assertEquals(name,LauncherTask.WifiCountry.region(index)?.name); assertSame(WifiRegions.all[index],LauncherTask.WifiCountry.region(index)) }
        assertNull(LauncherTask.WifiCountry.region(options.size))
    }
}
