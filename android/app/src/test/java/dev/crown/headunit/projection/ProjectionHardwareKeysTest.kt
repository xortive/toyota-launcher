package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class ProjectionHardwareKeysTest {
    @Test fun vendorCallbackConvertsKnownAndroidAndRotaryKeys() {
        val pairs=mapOf(87 to 4097,88 to 4098,5 to 4099,6 to 4100,576 to 4101,
            126 to 4102,127 to 4103,85 to 4104,550 to 4105,551 to 4106,547 to 4107,
            575 to 4108,574 to 4109,588 to 4110,587 to 4111)
        pairs.forEach { (android,fyt)->assertEquals(fyt,ProjectionHardwareKeys.fromAndroid(android)) }
        listOf(24,25,164,26,3,4).forEach { assertNull(ProjectionHardwareKeys.fromAndroid(it)) }
    }
    @Test fun connectedMediaAndRotaryUseFactoryCommands() {
        assertEquals(listOf(ProjectionHardwareKeys.Command(207,listOf(4))),ProjectionHardwareKeys.action(4097)!!.commands)
        assertEquals(listOf(ProjectionHardwareKeys.Command(203,listOf(3,-1))),ProjectionHardwareKeys.action(4105)!!.commands)
        assertEquals(listOf(ProjectionHardwareKeys.Command(203,listOf(2,1)),ProjectionHardwareKeys.Command(203,listOf(2,0))),ProjectionHardwareKeys.action(4107)!!.commands)
    }
    @Test fun callingRejectsMediaKeysAndReinterpretsDualFunctionButtons() {
        listOf(4097,4098,4101,4102,4103,4104,4105,4106,4107,4112).forEach { assertNull(ProjectionHardwareKeys.action(it,calling=true)) }
        assertEquals(listOf(ProjectionHardwareKeys.Command(208,listOf(1)),ProjectionHardwareKeys.Command(208,listOf(0))),ProjectionHardwareKeys.action(4110,calling=true)!!.commands)
        assertEquals(listOf(ProjectionHardwareKeys.Command(208,listOf(3)),ProjectionHardwareKeys.Command(208,listOf(0))),ProjectionHardwareKeys.action(4109,calling=true)!!.commands)
        assertNull(ProjectionHardwareKeys.action(4100,calling=false))
    }
    @Test fun voiceUsesFactoryPolarityAndRequestsProjectionBeforeInvocationWhenHidden() {
        assertEquals(listOf(0),ProjectionHardwareKeys.action(4101,voiceActive=false)!!.commands.single().values)
        assertEquals(listOf(1),ProjectionHardwareKeys.action(4101,voiceActive=true)!!.commands.single().values)
        assertTrue(ProjectionHardwareKeys.action(4101,showingProjection=false)!!.showProjection)
    }
}
