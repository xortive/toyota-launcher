package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test

class ReceiverPreparationTest {
    @Test fun frameRateChangeReconfiguresOnlyAnIdleReceiverWithAKnownDriverSide() {
        assertEquals(ReceiverPreparation.Reconfigure(1,30),ReceiverPreparation.plan(0,1,1,30,60))
        assertEquals(ReceiverPreparation.None,ReceiverPreparation.plan(4,1,1,30,60)) // connected session
        assertEquals(ReceiverPreparation.None,ReceiverPreparation.plan(0,null,1,30,60)) // driver side unknown
        assertEquals(ReceiverPreparation.Reconfigure(0,60),ReceiverPreparation.plan(0,0,null,60,null)) // adopted, never configured
    }
    @Test fun driverSideAloneUsesTheLighterCommand() {
        assertEquals(ReceiverPreparation.DriverSide(0),ReceiverPreparation.plan(0,0,1,60,60))
        assertEquals(ReceiverPreparation.None,ReceiverPreparation.plan(0,1,1,60,60))
    }
}
