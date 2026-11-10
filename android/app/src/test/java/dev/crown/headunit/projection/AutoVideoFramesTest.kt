package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class AutoVideoFramesTest {
    @Test fun saturatedQueueReturnsDroppedCreditsAndEventuallyReturnsEveryAcceptedCredit() {
        val tasks=mutableListOf<()->Unit>(); var consumed=0; var acked=0
        val frames=AutoVideoFrames({ true },{ tasks.add(it); true },{ _,_ -> consumed++ },{ throw it })
        repeat(25) { frames.submit(byteArrayOf(1),0) { acked++ } }
        assertEquals(16,frames.outstanding); assertEquals(9,acked)
        tasks.forEach { it() }; tasks.forEach { it() }
        assertEquals(25,acked); assertEquals(16,consumed); assertEquals(0,frames.outstanding)
    }
    @Test fun teardownAcknowledgesQueuedAndLateFramesWithoutDecoding() {
        var active=true; val tasks=mutableListOf<()->Unit>(); var consumed=0; var acked=0
        val frames=AutoVideoFrames({ active },{ tasks.add(it); true },{ _,_ -> consumed++ },{ throw it })
        repeat(4) { frames.submit(byteArrayOf(1),0) { acked++ } }
        active=false; frames.submit(byteArrayOf(1),0) { acked++ }; tasks.forEach { it() }
        assertEquals(0,consumed); assertEquals(5,acked); assertEquals(0,frames.outstanding)
    }
    @Test fun rejectedAndThrowingDispatchAlwaysReturnsItsFrameCredit() {
        for(throwing in listOf(false,true)) {
            var acked=0; var failures=0
            val frames=AutoVideoFrames({ true },{ if(throwing)throw java.util.concurrent.RejectedExecutionException(); false },
                { _,_ -> error("Should not decode") },{ failures++ })
            frames.submit(byteArrayOf(1),0) { acked++ }
            assertEquals(1,acked); assertEquals(0,frames.outstanding); assertEquals(if(throwing)1 else 0,failures)
        }
    }
    @Test fun consumptionFailureReturnsCreditAndReportsFailure() {
        var acked=0; var failed=0
        val frames=AutoVideoFrames({ true },{ it(); true },{ _,_ -> error("Decoder failed") },{ failed++ })
        frames.submit(byteArrayOf(1),0) { acked++ }
        assertEquals(1,acked); assertEquals(1,failed); assertEquals(0,frames.outstanding)
    }
    @Test fun ackFailureIsNotRetriedAndCannotLeakOutstandingWork() {
        var acked=0; var failed=0
        val frames=AutoVideoFrames({ true },{ it(); true },{ _,_ -> },{ failed++ })
        frames.submit(byteArrayOf(1),0) { acked++; error("ACK failed") }
        assertEquals(1,acked); assertEquals(1,failed); assertEquals(0,frames.outstanding)
    }
}
