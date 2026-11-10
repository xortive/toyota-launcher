package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class NativeRadioOwnerProfileTest {
    @Test fun knownOtherBackendKeepsModuleCommandsAndNativeFailureCannotFallBack() {
        for(type in 0..3)assertFalse(NativeRadioOwnerProfile.nativeCommands(type,true,true))
        assertTrue(NativeRadioOwnerProfile.nativeCommands(4,false,false))
        assertTrue(NativeRadioOwnerProfile.nativeCommands(null,false,true))
        assertFalse(NativeRadioOwnerProfile.nativeCommands(99,true,false))
        assertFalse(NativeRadioOwnerProfile.nativeCommands(null,false,false))
    }
    @Test fun nativeBackendOwnerFollowsInstalledFactoryProperty() {
        assertEquals(NativeRadioOwnerProfile.MAIN_SERVER,NativeRadioOwnerProfile.configured(4,true))
        assertEquals(NativeRadioOwnerProfile.STOCK_FRONTEND,NativeRadioOwnerProfile.configured(4,false))
    }
    @Test fun failedOrUnrecognizedCapabilityNeverAssignsPowerOwnership() {
        assertEquals(NativeRadioOwnerProfile.UNKNOWN,NativeRadioOwnerProfile.configured(null,false))
        assertEquals(NativeRadioOwnerProfile.UNKNOWN,NativeRadioOwnerProfile.configured(4,null))
        assertEquals(NativeRadioOwnerProfile.UNKNOWN,NativeRadioOwnerProfile.configured(99,true))
        assertEquals(NativeRadioOwnerProfile.OTHER_BACKEND,NativeRadioOwnerProfile.configured(1,true))
    }
}
