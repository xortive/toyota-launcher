package dev.crown.headunit.media

import dev.crown.headunit.model.PhoneState
import org.junit.Assert.*
import org.junit.Test

class BluetoothPowerTest {
    private fun state(value:Int?=1)=BluetoothState(connected=true,phone=PhoneState(phase=2),values=if(value==null)emptyMap() else mapOf(31 to value))
    @Test fun knownBinaryFeedbackProducesOnlyTheFactoryPowerArguments() {
        assertEquals(true,state().powerOn); assertEquals(false,state(0).powerOn)
        assertArrayEquals(intArrayOf(0),state().powerArguments(false,false,false,false))
        assertArrayEquals(intArrayOf(1),state(0).powerArguments(true,false,false,false))
        assertNull(state().powerArguments(true,false,false,false))
        for(value in listOf(null,-1,2,99))assertNull(state(value).powerArguments(false,false,false,false))
    }
    @Test fun callsProjectionTransferAndUnknownCallStatePreventWrites() {
        val s=state()
        assertNull(s.powerArguments(false,true,false,false))
        assertNull(s.powerArguments(false,false,true,false))
        assertNull(s.powerArguments(false,false,false,true))
        assertNull(s.copy(connected=false).powerArguments(false,false,false,false))
        for(phase in listOf(null,3,4,5,7,99))assertNull(s.copy(phone=PhoneState(phase=phase)).powerArguments(false,false,false,false))
        assertNull(s.copy(phone=PhoneState(phase=2,uncertainCall=true)).powerArguments(false,false,false,false))
    }
    @Test fun aWriteRemainsPendingUntilMatchingFeedback() {
        val p=BluetoothPowerTransition();p.request(false)
        p.observe(true,true);assertEquals(false,p.requested);assertFalse(p.unconfirmed)
        p.observe(true,false);assertNull(p.requested);assertFalse(p.unconfirmed)
    }
    @Test fun missingFeedbackAndTimeoutNeverInventAppliedPower() {
        val p=BluetoothPowerTransition();p.request(false);p.observe(true,null)
        assertNull(p.requested);assertTrue(p.unconfirmed)
        p.request(true);p.expire();assertNull(p.requested);assertTrue(p.unconfirmed)
        p.observe(true,true);assertFalse(p.unconfirmed)
        p.request(false);p.observe(false,null);assertNull(p.requested);assertFalse(p.unconfirmed)
    }
    @Test fun powerOffRetiresMediaAndRequiresFreshPhoneConnectionFeedback() {
        val s=state().copy(title="Old track",durationMs=240000,artworkPath="/data/old.png")
        val off=s.apply(31,intArrayOf(0),null)
        assertEquals("",off.title);assertNull(off.durationMs);assertNull(off.artworkPath);assertFalse(off.linked)
        val on=off.apply(31,intArrayOf(1),null);assertFalse(on.linked)
        assertTrue(on.apply(9,intArrayOf(2),null).linked)
    }
    @Test fun unexpectedPowerLossDuringACallKeepsCallOwnershipUncertain() {
        val off=state().copy(phone=PhoneState(phase=5)).apply(31,intArrayOf(0),null)
        assertTrue(off.phone.uncertainCall);assertTrue(off.phone.active)
        assertNull(off.powerArguments(true,false,false,false))
        assertFalse(off.apply(9,intArrayOf(0),null).phone.active)
    }
}
