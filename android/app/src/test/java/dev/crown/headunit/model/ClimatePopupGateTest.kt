package dev.crown.headunit.model

import org.junit.Assert.*
import org.junit.Test

class ClimatePopupGateTest {
    private val base=VehicleState.demo().copy(profileId=3146167)
    @Test fun commandTimeoutKeepsThePopupReady() {
        val g=ClimatePopupGate(); assertFalse(g.linked(true)); g.settle(base)
        // Fan, mode and failed-command status only republish the current state.
        assertFalse(g.changed(base)); assertTrue(g.ready)
        assertTrue(g.changed(base.copy(passenger=Temperature.Numeric(225))))
    }
    @Test fun disconnectDisablesThePopupUntilTheNextSettle() {
        val g=ClimatePopupGate(); g.linked(true); g.settle(base)
        assertTrue(g.linked(false)); assertFalse(g.ready)
        assertFalse(g.changed(VehicleState()))
        assertFalse(g.changed(base)); assertFalse(g.changed(base.copy(fan=7)))
        g.linked(true); g.settle(base.copy(fan=7))
        assertTrue(g.ready); assertTrue(g.changed(base.copy(fan=3)))
    }
}
