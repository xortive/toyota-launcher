package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class RadioRecoveryTest {
    @Test fun retiredSourceCannotReopenOrPublishHealthy() {
        val recovery=RadioRecovery();val lease=recovery.begin()
        assertTrue(recovery.healthy(lease))
        assertEquals(2000L,recovery.failed(lease,RadioFailure.AREA))
        recovery.retire()
        assertFalse(recovery.current(lease));assertFalse(recovery.healthy(lease))
        assertNull(recovery.failed(lease,RadioFailure.OPEN));assertFalse(recovery.ready)
        val replacement=recovery.begin()
        assertFalse(recovery.healthy(lease));assertTrue(recovery.healthy(replacement))
    }
    @Test fun flappingNativeQueriesExhaustBudgetAndExplicitRetryRestartsIt() {
        val recovery=RadioRecovery();val lease=recovery.begin()
        repeat(3) {
            assertEquals(2000L,recovery.failed(lease,RadioFailure.AREA))
            assertFalse(recovery.ready);assertTrue(recovery.healthy(lease))
        }
        assertNull(recovery.failed(lease,RadioFailure.TUNE))
        assertEquals(RadioFailure.TUNE,recovery.failure);assertFalse(recovery.ready)
        val retry=recovery.begin()
        assertEquals(2000L,recovery.failed(retry,RadioFailure.OPEN))
        assertFalse(recovery.current(lease))
    }
    @Test fun moduleConnectionAndOldBandCannotMaskNativeFailure() {
        val stale=RadioState(connected=true,values=mapOf(0 to 65536,1 to 9900))
        assertTrue(stale.ready)
        assertFalse(stale.copy(nativeReady=false).ready)
        assertTrue(stale.copy(nativeReady=true).ready)
        assertFalse(stale.copy(connected=false,nativeReady=true).ready)
    }
}
