package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class NativeRadioRdsWorkTest {
    @Test fun callbackBurstQueuesOneRefreshAndKeepsLatestAf() {
        val target=Any();val work=NativeRadioRdsWork<Any>()
        assertTrue(work.offer(target,1,NativeRadioRdsEvent(9,9810)))
        repeat(1000) { assertFalse(work.offer(target,1,NativeRadioRdsEvent(11,0))) }
        assertFalse(work.offer(target,1,NativeRadioRdsEvent(9,10010)))
        assertEquals(10010,work.take()?.frequency);assertNull(work.take())
        assertTrue(work.offer(target,1,NativeRadioRdsEvent(10,0)));assertNull(work.take()?.frequency)
    }
    @Test fun replacementOwnerAndSourceCannotInheritOldAf() {
        val old=Any();val next=Any();val work=NativeRadioRdsWork<Any>()
        assertTrue(work.offer(old,1,NativeRadioRdsEvent(9,9810)))
        assertFalse(work.offer(next,1,NativeRadioRdsEvent(10,0)))
        val replacement=work.take()!!;assertSame(next,replacement.target);assertNull(replacement.frequency)
        assertTrue(work.offer(next,1,NativeRadioRdsEvent(9,10010)))
        assertFalse(work.offer(next,2,NativeRadioRdsEvent(10,0)))
        assertEquals(2,work.take()?.generation)
    }
}
