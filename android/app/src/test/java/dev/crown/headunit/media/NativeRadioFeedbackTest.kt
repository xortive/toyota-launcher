package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class NativeRadioFeedbackTest {
    @Test fun configurationUsesPtyConfigRatherThanReceivedPtyType() {
        val values=mapOf("AFconfig" to 1,"TAconfig" to 0,"PTYconfig" to 7,"PTYtype" to 22)
        val result=NativeRadioFeedback.settings(RadioState(),values::get)
        assertEquals(7,result.values[5]); assertEquals(1,result.values[6]); assertEquals(0,result.values[9])
    }
    @Test fun missingConfigurationDoesNotInventDefaultsOrUseOtherPtyKey() {
        val original=RadioState(values=mapOf(5 to 3,6 to 1,9 to 1))
        assertEquals(original,NativeRadioFeedback.settings(original,mapOf("PTYtype" to 22)::get))
    }
    @Test fun actualReceptionDoesNotReplaceConfiguredSearchOptions() {
        val configured=RadioState(values=mapOf(0 to 65536,5 to 7,6 to 1,9 to 1,21 to 1))
        val received=NativeRadioFeedback.reception(configured,0,mapOf("TPstate" to 1,"TAstate" to 0,"PTYstate" to 22)::get)
        assertEquals(configured.values,received.values)
        assertEquals(false,received.receivedStereo)
        assertEquals(true,received.trafficProgramme)
        assertEquals(false,received.trafficAnnouncement)
        assertEquals(22,received.receivedProgrammeType)
    }
    @Test fun failedOrUnsupportedQueriesClearReceptionInsteadOfKeepingStaleStation() {
        val original=RadioState(values=mapOf(0 to 65536),receivedStereo=true,trafficProgramme=true,trafficAnnouncement=true,receivedProgrammeType=7)
        val result=NativeRadioFeedback.reception(original,null) { null }
        assertNull(result.receivedStereo); assertNull(result.trafficProgramme); assertNull(result.trafficAnnouncement); assertNull(result.receivedProgrammeType)
        val invalid=NativeRadioFeedback.reception(original,2) { -1 }
        assertEquals(result,invalid)
    }
    @Test fun bandOrFrequencyChangesRetireReceptionButDuplicateSnapshotsRetainIt() {
        val original=RadioState(values=mapOf(0 to 65536,1 to 8750),receivedStereo=true,receivedProgrammeType=7)
        assertEquals(original,original.apply(0,intArrayOf(65536),null))
        assertEquals(original,original.apply(1,intArrayOf(8750),null))
        assertNull(original.apply(0,intArrayOf(0),null).receivedStereo)
        assertNull(original.apply(1,intArrayOf(8950),null).receivedProgrammeType)
        assertNull(NativeRadioFeedback.reception(original.copy(values=mapOf(0 to 0)),1) { null }.receivedStereo)
    }
}
