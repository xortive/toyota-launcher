package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class ProjectionCapabilitiesTest {
    @Test fun bluetoothUsesOnlyConfirmedTypeAndNeverFallsBackToAndroidBridge() {
        assertEquals(ProjectionBluetoothBackend.INTERNAL,ProjectionCapabilities.bluetooth { "0" })
        assertEquals(ProjectionBluetoothBackend.EXTERNAL,ProjectionCapabilities.bluetooth { "8" })
        for(value in listOf("","garbled","-1"))assertEquals(ProjectionBluetoothBackend.UNKNOWN,ProjectionCapabilities.bluetooth { value })
        assertEquals(ProjectionBluetoothBackend.UNKNOWN,ProjectionCapabilities.bluetooth { throw SecurityException("private details") })
    }
    @Test fun wiredSessionsAndUnlinkedPhonesDoNotNeedBluetoothAdvertisementCapability() {
        assertFalse(CarplayBluetoothPolicy.needsAdvertisement(false,true,"fixture"))
        assertFalse(CarplayBluetoothPolicy.needsAdvertisement(true,false,"fixture"))
        assertFalse(CarplayBluetoothPolicy.needsAdvertisement(true,true,null))
        assertTrue(CarplayBluetoothPolicy.needsAdvertisement(true,true,"fixture"))
    }
    @Test fun mixerRequiresKnownBoardAndReadableConfiguration() {
        fun capability(board:String,off:String="",noMix:String="")=ProjectionCapabilities.mixer { key -> when(key) {
            "ro.board.platform"->board; "persist.lsec.cp.audiooff"->off; else->noMix
        } }
        assertEquals(ProjectionMixerCapability.ENABLED,capability("ums512"))
        assertEquals(ProjectionMixerCapability.ENABLED,capability("ums512","0","0"))
        assertEquals(ProjectionMixerCapability.UNKNOWN,capability(""))
        assertEquals(ProjectionMixerCapability.UNKNOWN,capability("ums512","garbled","0"))
        assertEquals(ProjectionMixerCapability.UNKNOWN,capability("ums512","0","garbled"))
        assertEquals(ProjectionMixerCapability.UNKNOWN,ProjectionCapabilities.mixer { throw SecurityException() })
    }
    @Test fun knownFactoryExclusionsDoNotDependOnIrrelevantPropertyReads() {
        assertEquals(ProjectionMixerCapability.DISABLED,ProjectionCapabilities.mixer { if(it=="ro.board.platform")"8830XYZ" else throw SecurityException() })
        assertEquals(ProjectionMixerCapability.DISABLED,ProjectionCapabilities.mixer { when(it) {
            "ro.board.platform"->"ums512"; "persist.lsec.cp.audiooff"->"1"; else->throw SecurityException()
        } })
        assertEquals(ProjectionMixerCapability.DISABLED,ProjectionCapabilities.mixer { if(it=="persist.lsec.cp.nomix")"2" else "ums512" })
    }
    @Test fun unknownCapabilityNeverEnablesAProprietaryRoute() {
        val routes=ProjectionMixerRoutes()
        val active=ProjectionAudioSnapshot(navigationRoute=true,voiceRoute=true,callRoute=true)
        assertTrue(routes.reconcile(ProjectionMixerCapability.UNKNOWN,active).isEmpty())
        assertTrue(routes.reconcile(ProjectionMixerCapability.DISABLED,active).isEmpty())
    }
    @Test fun capabilityRecoveryReplaysCurrentDesiredStateWithoutStaleDeltaOrDuplicateWrites() {
        val routes=ProjectionMixerRoutes(); val active=ProjectionAudioSnapshot(navigationRoute=true)
        routes.reconcile(ProjectionMixerCapability.UNKNOWN,active)
        assertEquals(listOf(ProjectionAudioRoute(157,true)),routes.reconcile(ProjectionMixerCapability.ENABLED,active))
        assertTrue(routes.reconcile(ProjectionMixerCapability.ENABLED,active).isEmpty())
        assertEquals(listOf(ProjectionAudioRoute(157,false)),routes.reconcile(ProjectionMixerCapability.UNKNOWN,active))
        assertTrue(routes.reconcile(ProjectionMixerCapability.UNKNOWN,active).isEmpty())
        assertTrue(routes.reconcile(ProjectionMixerCapability.ENABLED,ProjectionAudioSnapshot()).isEmpty())
    }
    @Test fun disabledAndUnknownCapabilitiesReleaseOnlyRoutesSubmittedByThisOwner() {
        for(capability in listOf(ProjectionMixerCapability.UNKNOWN,ProjectionMixerCapability.DISABLED)) {
            val routes=ProjectionMixerRoutes(); val active=ProjectionAudioSnapshot(voiceRoute=true,callRoute=true)
            assertEquals(setOf(ProjectionAudioRoute(156,true),ProjectionAudioRoute(159,true)),routes.reconcile(ProjectionMixerCapability.ENABLED,active).toSet())
            assertEquals(setOf(ProjectionAudioRoute(156,false),ProjectionAudioRoute(159,false)),routes.reconcile(capability,active).toSet())
            assertTrue(routes.reconcile(capability,ProjectionAudioSnapshot()).isEmpty())
        }
    }
}
