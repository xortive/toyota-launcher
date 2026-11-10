package dev.crown.headunit.projection

import dev.crown.headunit.media.BluetoothState
import dev.crown.headunit.model.PhoneState
import org.junit.Assert.*
import org.junit.Test

class AutoPairingReadinessTest {
    private val phone="02:00:00:00:00:01"
    private fun state()=BluetoothState(connected=true,address=phone,phone=PhoneState(phase=2))
    @Test fun onlyTheIdleLiveRequestingPhoneIsReady() {
        assertTrue(AutoPairingReadiness.ready(state(),phone))
        assertTrue(AutoPairingReadiness.ready(state(),"020000000001"))
        assertFalse(AutoPairingReadiness.ready(state(),"02:00:00:00:00:02"))
        assertFalse(AutoPairingReadiness.ready(state().copy(connected=false),phone))
        assertFalse(AutoPairingReadiness.ready(state().copy(values=mapOf(31 to 0)),phone))
    }
    @Test fun aRememberedAddressOrActiveUnknownCallCannotEstablishReadiness() {
        for(phase in listOf(null,0,1,3,4,5,6,7,99))assertFalse(AutoPairingReadiness.ready(state().copy(phone=PhoneState(phase=phase)),phone))
        assertFalse(AutoPairingReadiness.ready(state().copy(phone=PhoneState(phase=2,uncertainCall=true)),phone))
        for(value in listOf(null,"","not a phone","02:00:00:00:00","02:00:00:00:00:01/"))assertFalse(AutoPairingReadiness.ready(state(),value))
    }
}
