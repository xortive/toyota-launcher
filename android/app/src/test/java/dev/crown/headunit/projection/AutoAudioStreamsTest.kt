package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class AutoAudioStreamsTest {
    @Test fun aCallSuppressesEveryProjectedStreamWithoutLosingItsNativeState() {
        val active=AutoAudioStreams(true,true,true,true)
        assertEquals(AutoAudioStreams(),active.routed(true,true,true,true))
        assertEquals(active,active.routed(true,true,true,false))
    }
    @Test fun fmSelectionBlocksContinuousMediaWhileGuidanceAndSpeechRemainEligible() {
        val active=AutoAudioStreams(true,true,true,true)
        assertEquals(AutoAudioStreams(false,true,true,true),active.routed(false,true,true,false))
        assertEquals(AutoAudioStreams(),active.routed(false,false,false,false))
    }
    @Test fun aStreamEndingDuringACallIsNotResurrectedOnCallEnd() {
        val active=AutoAudioStreams(true,true,true,true).update("navigation",false).update("assistant",false)
        assertEquals(AutoAudioStreams(),active.routed(true,true,true,true))
        assertEquals(AutoAudioStreams(true,false,true,false),active.routed(true,true,true,false))
        assertEquals(active,active.update("unknown",true))
    }
}
