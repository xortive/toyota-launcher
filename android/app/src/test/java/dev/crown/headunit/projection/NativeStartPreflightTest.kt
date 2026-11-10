package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class NativeStartPreflightTest {
    @Test fun mirrorsFactoryNormalizationWithoutGuessingNativeStatusMeaning() {
        for(reply in listOf(-1,0,1,127,129)) {
            val state=NativeStartPreflight.evaluate(true,reply)
            assertEquals(129,state.status); assertTrue(state.allowed)
        }
        for(reply in listOf(128,130,255)) {
            val state=NativeStartPreflight.evaluate(true,reply)
            assertEquals(reply,state.status); assertFalse(state.allowed)
        }
    }
    @Test fun disabledNativeReceiverNeverPassesPreflight() {
        assertFalse(NativeStartPreflight.evaluate(false,129).allowed)
        assertFalse(NativeStartPreflight.evaluate(false,0).allowed)
    }
}
