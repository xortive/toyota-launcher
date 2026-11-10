package dev.crown.headunit.projection

import java.lang.reflect.InvocationTargetException
import org.junit.Assert.*
import org.junit.Test

class StartupReceiverOwnershipTest {
    private class Receiver:AutoCloseable {
        var closed=false
        override fun close() { closed=true }
    }
    @Test fun absentBinderIsMissingRatherThanIdle() {
        assertEquals(StartupReceiverOwnership.Missing,
            StartupReceiverOwnership.probe<Receiver>({ null },{ error("No receiver to query") }))
    }
    @Test fun confirmedIdleAndEveryAdoptableStateStayDistinctAndCloseProbe() {
        for(state in 0..4) {
            val receiver=Receiver()
            val result=StartupReceiverOwnership.probe({ receiver },{ state })
            assertEquals(if(state==0)StartupReceiverOwnership.Idle else StartupReceiverOwnership.Active(state),result)
            assertTrue(receiver.closed)
        }
    }
    @Test fun deniedLookupAndDescriptorMismatchAreUnknownWithoutLeakingDetails() {
        for(failure in listOf(InvocationTargetException(SecurityException("private identifier")),
            IllegalStateException("private descriptor"))) {
            val result=StartupReceiverOwnership.probe<Receiver>({ throw failure },{ 0 })
            assertTrue(result is StartupReceiverOwnership.Unknown)
            val message=(result as StartupReceiverOwnership.Unknown).message
            assertFalse(message.contains("private"))
            assertTrue(message.contains(receiverRootCause(failure).javaClass.simpleName))
        }
    }
    @Test fun queryFailureClosesProbeAndDoesNotAuthorizeCleanup() {
        val receiver=Receiver()
        val result=StartupReceiverOwnership.probe({ receiver },{ throw IllegalStateException("private payload") })
        assertTrue(result is StartupReceiverOwnership.Unknown)
        assertNotEquals(StartupReceiverOwnership.Idle,result)
        assertTrue(receiver.closed)
    }
    @Test fun unsupportedNativeStatesStayUnknown() {
        for(value in listOf(-1,5,99)) {
            assertTrue(StartupReceiverOwnership.probe({ Receiver() },{ value }) is StartupReceiverOwnership.Unknown)
        }
    }
    @Test fun timeoutPreventsLateLookupAndCleanupCompletions() {
        val gate=StartupRecoveryGate { true }
        assertTrue(gate.pending)
        assertTrue(gate.finish())
        assertFalse(gate.pending)
        assertFalse(gate.finish())
    }
    @Test fun recreationAndTeardownRejectStaleCompletion() {
        var current=true
        val old=StartupRecoveryGate { current }
        current=false
        assertFalse(old.pending)
        assertFalse(old.finish())
        val replacement=StartupRecoveryGate { true }
        assertTrue(replacement.finish())
        assertFalse(old.finish())
    }
}
