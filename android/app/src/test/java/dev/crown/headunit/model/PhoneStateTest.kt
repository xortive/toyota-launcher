package dev.crown.headunit.model

import org.junit.Assert.*
import org.junit.Test

class PhoneStateTest {
    @Test fun onlyLiveCallsHaveControls() {
        assertNull(PhoneState(phase=2).command(PhoneAction.END))
        val ringing=PhoneState().apply(9,intArrayOf(4),null)
        assertTrue(ringing.active); assertTrue(ringing.ringing)
        assertEquals(9,ringing.command(PhoneAction.ANSWER)?.command)
        assertEquals(10,ringing.command(PhoneAction.END)?.command)
        val talking=ringing.apply(9,intArrayOf(5),null).apply(12,intArrayOf(123400),null)
        assertEquals(123400,talking.elapsedMillis)
        assertNull(talking.command(PhoneAction.ANSWER))
        assertArrayEquals(intArrayOf(2),talking.command(PhoneAction.AUDIO)?.values)
        assertNull(talking.command(PhoneAction.MUTE))
        assertEquals(42,talking.copy(muted=false).command(PhoneAction.MUTE)?.command)
        assertFalse(talking.apply(9,intArrayOf(2),null).active)
    }
}
