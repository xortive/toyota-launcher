package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class ProjectionPhoneFeedbackTest {
    @Test fun communicationExceptionDoesNotAssertWeakSignalOrPhoneMisconfiguration() {
        val feedback=ProjectionPhoneFeedback.fromCapability(-2)!!
        assertEquals(ProjectionPhoneFeedback.Kind.COMMUNICATION_INTERRUPTED,feedback.kind)
        assertFalse(feedback.requiresPhoneAction)
        assertTrue(feedback.message.contains("Reconnecting"))
        assertFalse(feedback.message.contains("signal"))
    }
    @Test fun unsupportedIosAndBluetoothSettingsHaveActionablePhoneFeedback() {
        val ios=ProjectionPhoneFeedback.fromCapability(-1)!!
        assertEquals(ProjectionPhoneFeedback.Kind.UNSUPPORTED_IOS,ios.kind)
        assertTrue(ios.requiresPhoneAction)
        assertTrue(ios.message.contains("reports"))
        val bluetooth=ProjectionPhoneFeedback.fromCapability(0)!!
        assertEquals(ProjectionPhoneFeedback.Kind.CHECK_BLUETOOTH_SETTINGS,bluetooth.kind)
        assertTrue(bluetooth.requiresPhoneAction)
        assertTrue(bluetooth.message.contains("Bluetooth settings"))
    }
    @Test fun otherExplicitStatesClearFactoryAdvisoryWithoutInventingAnError() {
        listOf(Int.MIN_VALUE,-99,1,2,4,99).forEach { assertNull(ProjectionPhoneFeedback.fromCapability(it)) }
        assertEquals(ProjectionPhoneFeedback.fromCapability(0),ProjectionPhoneFeedback.fromCapability(0))
    }
}
