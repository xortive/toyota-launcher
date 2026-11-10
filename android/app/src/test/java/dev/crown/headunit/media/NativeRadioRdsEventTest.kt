package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class NativeRadioRdsEventTest {
    private val fm=RadioState(connected=true,minimum=8750,maximum=10800,step=10,values=mapOf(0 to 65536,15 to 1,1 to 9010))
    @Test fun onlyCapturedCallbackIdsAreSupported() {
        for(id in 0..11)assertEquals(id in listOf(0,1,2,6,7,8,9,10,11),NativeRadioRdsEvent(id,0).supported)
        assertFalse(NativeRadioRdsEvent(-1,0).supported);assertFalse(NativeRadioRdsEvent(12,0).supported)
    }
    @Test fun afSwitchRequiresReportedFmRdsAndValidRegion() {
        assertEquals(9810,NativeRadioRdsEvent(9,9810).switchedFrequency(fm))
        for(n in listOf(-1,0,8749,10801))assertNull(NativeRadioRdsEvent(9,n).switchedFrequency(fm))
        assertNull(NativeRadioRdsEvent(10,9810).switchedFrequency(fm))
        assertNull(NativeRadioRdsEvent(9,9810).switchedFrequency(fm.copy(values=fm.values+(15 to 0))))
        assertNull(NativeRadioRdsEvent(9,9810).switchedFrequency(fm.copy(values=fm.values+(0 to 0))))
        assertNull(NativeRadioRdsEvent(9,9810).switchedFrequency(fm.copy(minimum=null)))
        assertNull(NativeRadioRdsEvent(9,9810).switchedFrequency(fm.copy(values=fm.values-15)))
    }
    @Test fun textCannotRetainOldFmReceptionAfterReadFailureOrRdsOff() {
        val old=fm.copy(station="Old PS",text="Old text")
        val cleared=NativeRadioFeedback.text(old,null,null,null)
        assertEquals("",cleared.station);assertEquals("",cleared.text)
        for(s in listOf(old.copy(values=old.values+(15 to 0)),old.copy(values=old.values+(0 to 0)))) {
            val next=NativeRadioFeedback.text(s,"PS".toByteArray(),"Text".toByteArray(),4)
            assertEquals("",next.station);assertEquals("",next.text)
        }
    }
    @Test fun factoryTextSizeZeroAndBoundedBuffersClearText() {
        val valid=NativeRadioFeedback.text(fm,"  PS\u0000".toByteArray(),"Text\u0000".toByteArray(),4)
        assertEquals("PS",valid.station);assertEquals("Text",valid.text)
        assertEquals("",NativeRadioFeedback.text(fm,null,"Stale".toByteArray(),0).text)
        assertEquals("",NativeRadioFeedback.text(fm,null,"Stale".toByteArray(),-1).text)
        val large=NativeRadioFeedback.text(fm,ByteArray(257),ByteArray(257),257)
        assertEquals("",large.station);assertEquals("",large.text)
    }
}
