package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class AutoIoRetirementTest {
    @Test fun watchdogNotificationDoesNotAuthorizeDestructionOfLiveThreads() {
        var time=0L
        val gate=AutoIoRetirement({AutoIoSnapshot(true,Thread.State.RUNNABLE,Thread.State.TERMINATED,1,true)},
            {time},{time+=it})
        assertFalse(gate.await(true,200));assertEquals(200,time)
    }
    @Test fun bothThreadExitAndActualCompletionNotificationAreRequired() {
        val done=AutoIoSnapshot(true,Thread.State.TERMINATED,Thread.State.TERMINATED,0,true)
        assertTrue(done.retired(true))
        assertFalse(done.copy(remaining=1).retired(true))
        assertFalse(done.copy(notified=false).retired(true))
        assertFalse(done.copy(reader=Thread.State.NEW).retired(true))
        assertFalse(done.copy(known=false).retired(true))
    }
    @Test fun delayedExitCanCompleteWithoutReplacingTheLiveSession() {
        var time=0L;var reads=0
        val gate=AutoIoRetirement({reads++;if(time<100)AutoIoSnapshot(true,Thread.State.WAITING,Thread.State.RUNNABLE,2,true)
            else AutoIoSnapshot(true,Thread.State.TERMINATED,Thread.State.TERMINATED,0,true)},
            {time},{time+=it})
        assertTrue(gate.await(true,200));assertEquals(100,time);assertEquals(3,reads)
    }
    @Test fun unavailableLayoutAndPartialStartupDoNotBecomeIdle() {
        assertTrue(AutoIoSnapshot(true).retired(false))
        assertFalse(AutoIoSnapshot().retired(false))
        assertFalse(AutoIoSnapshot(true,Thread.State.TERMINATED).retired(false))
        var time=0L
        assertFalse(AutoIoRetirement({error("Unsupported layout")},{time},{time+=it}).await(true,100))
    }
    @Test fun failedRetirementBlocksReplacementAcrossServiceOwners() {
        val ownership=AutoReceiverLease();val old=ownership.acquire()!!
        assertNull(ownership.acquire())
        ownership.release(old,false);assertNull(ownership.acquire())
        ownership.release(Any(),true);assertNull(ownership.acquire())
        ownership.release(old,true);assertNotNull(ownership.acquire())
    }
    @Test fun lateFormerOwnerCannotReleaseReplacement() {
        val ownership=AutoReceiverLease();val old=ownership.acquire()!!
        ownership.release(old,true);val next=ownership.acquire()!!
        ownership.release(old,true);assertNull(ownership.acquire())
        ownership.release(next,true);assertNotNull(ownership.acquire())
    }
}
