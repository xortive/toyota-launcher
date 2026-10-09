package dev.crown.headunit.media

import dev.crown.headunit.model.PhoneState
import org.junit.Assert.*
import org.junit.Test

class PhoneActionsTest {
    @Test fun noDisconnectForUnconnectedOrRememberedPhone() {
        assertFalse(BluetoothState().canDisconnectPhone(false,false))
        assertFalse(BluetoothState(connected=true,address="AA:BB:CC:DD:EE:FF",name="Remembered phone").canDisconnectPhone(false,false))
    }
    @Test fun disconnectSupportsBluetoothCallsAudioOnlyAndProjectionOnly() {
        assertTrue(BluetoothState(connected=true,phone=PhoneState(phase=2)).canDisconnectPhone(false,false))
        assertTrue(BluetoothState(connected=true,values=mapOf(34 to 2)).canDisconnectPhone(false,false))
        assertTrue(BluetoothState().canDisconnectPhone(true,false))
    }
    @Test fun disconnectDisappearsAfterDisconnectAndDuringCalls() {
        val linked=BluetoothState(connected=true,phone=PhoneState(phase=2))
        assertFalse(linked.canDisconnectPhone(true,true))
        assertFalse(linked.copy(connected=false).canDisconnectPhone(false,false))
        assertFalse(linked.copy(phone=PhoneState(phase=0)).canDisconnectPhone(false,false))
    }
}
