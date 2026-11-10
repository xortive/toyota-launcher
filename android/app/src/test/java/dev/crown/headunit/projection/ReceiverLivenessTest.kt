package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class ReceiverLivenessTest {
    @Test fun receiverIsPreparedWithoutAnyPhoneOrProjectionSelection() {
        val effects=mutableListOf<ReceiverLivenessEffect>(); val life=ReceiverLiveness(effects::add)
        life.accept(ReceiverLivenessEvent.Start); assertEquals(listOf(ReceiverLivenessEffect.Lookup(1)),effects)
        life.accept(ReceiverLivenessEvent.Ready(1)); life.accept(ReceiverLivenessEvent.Start)
        assertEquals(ReceiverAvailability.READY,life.availability)
        assertEquals(1,effects.count { it is ReceiverLivenessEffect.Lookup })
    }
    @Test fun missingReceiverRetriesIndefinitelyAtFactoryCadence() {
        val effects=mutableListOf<ReceiverLivenessEffect>(); val life=ReceiverLiveness(effects::add)
        life.accept(ReceiverLivenessEvent.Start)
        repeat(100) { life.accept(ReceiverLivenessEvent.Missing(life.epoch)); life.accept(ReceiverLivenessEvent.Recheck(life.epoch)) }
        assertEquals(100,effects.count { it==ReceiverLivenessEffect.Schedule(1,800) })
        assertEquals(ReceiverAvailability.FINDING,life.availability)
    }
    @Test fun deathInvalidatesOldCallbacksAndRebindsAt800ms() {
        val effects=mutableListOf<ReceiverLivenessEffect>(); val life=ReceiverLiveness(effects::add)
        life.accept(ReceiverLivenessEvent.Start); life.accept(ReceiverLivenessEvent.Ready(1)); life.accept(ReceiverLivenessEvent.Died(1))
        assertEquals(ReceiverLivenessEffect.Schedule(2,800),effects.last())
        life.accept(ReceiverLivenessEvent.Ready(1)); life.accept(ReceiverLivenessEvent.Died(1))
        assertEquals(2L,life.epoch); assertEquals(ReceiverAvailability.WAITING,life.availability)
        life.accept(ReceiverLivenessEvent.Recheck(2)); life.accept(ReceiverLivenessEvent.Ready(2)); assertEquals(ReceiverAvailability.READY,life.availability)
    }
    @Test fun shutdownCancelsTimerAndRejectsLateAcquisition() {
        val effects=mutableListOf<ReceiverLivenessEffect>(); val life=ReceiverLiveness(effects::add)
        life.accept(ReceiverLivenessEvent.Start); life.accept(ReceiverLivenessEvent.Missing(1)); life.accept(ReceiverLivenessEvent.Stop)
        val count=effects.size; life.accept(ReceiverLivenessEvent.Recheck(1)); life.accept(ReceiverLivenessEvent.Ready(1))
        assertEquals(count,effects.size); assertEquals(ReceiverAvailability.STOPPED,life.availability)
    }
    @Test fun wakeAcceleratesWaitingLookupWithoutCreatingConcurrentWork() {
        val effects=mutableListOf<ReceiverLivenessEffect>(); val life=ReceiverLiveness(effects::add)
        life.accept(ReceiverLivenessEvent.Start); life.accept(ReceiverLivenessEvent.Wake)
        assertEquals(1,effects.size)
        life.accept(ReceiverLivenessEvent.Missing(1)); life.accept(ReceiverLivenessEvent.Wake)
        assertEquals(ReceiverLivenessEffect.Lookup(1),effects.last())
    }
}
