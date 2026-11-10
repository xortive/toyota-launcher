package dev.crown.headunit.model

import org.junit.Assert.*
import org.junit.Test

class MultiCallTest {
    private fun dual(phase:Int=5)=PhoneState(phase=phase,hfp=1,muted=false).apply(8,null,arrayOf("5552000","5551000"))
    @Test fun exactFactoryFramingPreservesBothNumbersIncludingWithheldCallerId() {
        val p=dual(); assertEquals("5551000",p.number); assertEquals("5552000",p.otherNumber); assertTrue(p.multiCall)
        val withheld=p.apply(8,null,arrayOf("","5551000")); assertTrue(withheld.multiCall); assertNull(withheld.otherNumber)
        val single=p.apply(8,null,arrayOf("5553000")); assertFalse(single.multiCall); assertNull(single.otherNumber)
        assertEquals(p,p.apply(8,null,null)); val unknown=p.apply(8,null,arrayOf("a","b","c")); assertTrue(unknown.unknownNumbers)
        for(action in PhoneAction.entries)assertNull(unknown.command(action))
        assertTrue(unknown.apply(9,intArrayOf(5),null).unknownNumbers)
        assertNotNull(unknown.apply(8,null,arrayOf("held","current")).command(PhoneAction.SWAP))
        val privateNumber=p.apply(8,null,arrayOf(null,"5551000")); assertTrue(privateNumber.multiCall); assertNull(privateNumber.otherNumber)
    }
    @Test fun waitingCallUsesSwapAndHangHeldRatherThanGenericAnswerEnd() {
        val p=dual(4)
        assertNull(p.command(PhoneAction.ANSWER)); assertNull(p.command(PhoneAction.END)); assertEquals(39,p.command(PhoneAction.MERGE)!!.command)
        assertEquals(32,p.command(PhoneAction.SWAP)!!.command)
        assertEquals(33,p.command(PhoneAction.END_HELD)!!.command)
        assertEquals(34,p.command(PhoneAction.END_CURRENT)!!.command)
    }
    @Test fun heldCallProvidesExactNoArgumentCommandsAndConferenceOnlyProvidesEndAll() {
        val p=dual()
        for((action,code) in listOf(PhoneAction.SWAP to 32,PhoneAction.MERGE to 39,PhoneAction.END_CURRENT to 34,PhoneAction.END_HELD to 33)) {
            val command=p.command(action)!!; assertEquals(code,command.command); assertArrayEquals(intArrayOf(),command.values)
        }
        val conference=p.apply(9,intArrayOf(7),null); assertTrue(conference.active)
        assertEquals(10,conference.command(PhoneAction.END)!!.command)
        for(action in listOf(PhoneAction.SWAP,PhoneAction.MERGE,PhoneAction.END_CURRENT,PhoneAction.END_HELD))assertNull(conference.command(action))
    }
    @Test fun overlapKeepsSourceGuardAndTimerUntilConfirmedLastCallEnds() {
        val p=dual().apply(12,intArrayOf(45000),null)
        val waiting=p.apply(9,intArrayOf(4),null); assertTrue(waiting.active); assertEquals(45000,waiting.elapsedMillis)
        val talking=waiting.apply(9,intArrayOf(5),null).apply(8,null,arrayOf("5552000")); assertTrue(talking.active)
        val idle=talking.apply(9,intArrayOf(2),null); assertFalse(idle.active); assertNull(idle.number); assertNull(idle.otherNumber); assertFalse(idle.multiCall)
    }
    @Test fun disconnectedStateRejectsLateNumberCallbacksAndActions() {
        val p=dual().apply(9,intArrayOf(0),null).apply(8,null,arrayOf("stale held","stale current"))
        assertNull(p.number); assertNull(p.otherNumber)
        for(action in PhoneAction.entries)assertNull(p.command(action))
    }
    @Test fun unknownPhasePreservesOwnershipButNeverGuessesControlsAndPairingIsNotACall() {
        val unknown=dual().apply(9,intArrayOf(99),null)
        assertEquals(99,unknown.rawPhase); assertNull(unknown.phase); assertTrue(unknown.active)
        for(action in PhoneAction.entries)assertNull(unknown.command(action))
        assertFalse(unknown.apply(9,intArrayOf(6),null).active)
    }
    @Test fun callerLookupUsesExactNormalizedUniqueMatchesForBothCalls() {
        val p=dual().resolveCallers(listOf("Current name" to "555-1000","Held name" to "(555) 2000"))
        assertEquals("Current name",p.currentCaller); assertEquals("Held name",p.otherCaller)
        assertNull(dual().resolveCallers(listOf("A" to "5551000","B" to "5551000")).callerName)
        assertNull(dual().resolveCallers(listOf("Wrong suffix match" to "+1 5551000")).callerName)
        assertNull(p.apply(8,null,arrayOf("5553000")).callerName)
    }
    @Test fun routeAndMuteAreAvailableThroughoutOverlapWithKnownFeedback() {
        for(phase in listOf(4,5,7)) {
            val p=dual(phase); assertArrayEquals(intArrayOf(2),p.command(PhoneAction.AUDIO)!!.values)
            assertEquals(42,p.command(PhoneAction.MUTE)!!.command)
        }
    }
    @Test fun overlappingAndUnknownCallsCannotReleaseTheChosenEntertainmentSource() {
        val policy=dev.crown.headunit.media.AudioPolicy(dev.crown.headunit.media.AudioSource.RADIO)
        var p=dual()
        for(value in listOf(4,5,7,99)) {
            p=p.apply(9,intArrayOf(value),null); assertNull(policy.call(p.active))
            assertFalse(policy.select(dev.crown.headunit.media.AudioSource.BLUETOOTH))
        }
        p=p.apply(9,intArrayOf(2),null)
        assertEquals(dev.crown.headunit.media.AudioSource.RADIO,policy.call(p.active))
        assertTrue(policy.select(dev.crown.headunit.media.AudioSource.BLUETOOTH))
    }
    @Test fun dtmfFramingIsAvailableForCurrentTalkingAndConferenceCallsOnly() {
        for(phase in listOf(5,7)) {
            val p=dual(phase)
            for(digit in 0..9)assertArrayEquals(intArrayOf(digit+2),p.dtmf(digit.toString())!!.values)
            assertEquals(6,p.dtmf("*")!!.command); assertArrayEquals(intArrayOf(13),p.dtmf("*")!!.values)
            assertArrayEquals(intArrayOf(14),p.dtmf("#")!!.values); assertNull(p.dtmf("12"))
        }
        assertNull(dual(4).dtmf("1")); assertNull(dual().apply(9,intArrayOf(0),null).dtmf("1"))
    }
}
