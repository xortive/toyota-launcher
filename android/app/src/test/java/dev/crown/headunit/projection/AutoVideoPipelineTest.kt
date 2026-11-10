package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class AutoVideoPipelineTest {
    private class Codec(val rendered:()->Unit):AutoVideoCodec {
        var closed=0
        var inputFailure=false; var outputFailure=false
        val packets=mutableListOf<ByteArray>()
        override fun submit(bytes:ByteArray,timestamp:Long) {
            if(inputFailure)error("private native input details")
            packets.add(bytes.copyOf())
        }
        override fun drain() { if(outputFailure)error("private native output details") }
        override fun close() { closed++ }
    }
    private class Fixture {
        val codecs=mutableListOf<Codec>(); val failures=mutableListOf<String>(); var rendered=0
        var failCreate=false
        val pipeline=AutoVideoPipeline({ _,_,_,callback ->
            if(failCreate)error("private native configure details")
            Codec(callback).also(codecs::add)
        },failures::add,{ rendered++ })
    }
    @Test fun configureFailureReportsOnceAndDoesNotSilentlyCreateAnotherCodec() {
        val f=Fixture(); f.failCreate=true; f.pipeline.surface(Any())
        f.pipeline.frame(byteArrayOf(1),0); f.pipeline.surface(Any()); f.pipeline.configuration(byteArrayOf(2)); f.pipeline.drain()
        assertEquals(1,f.failures.size); assertTrue(f.failures.single().contains("configure (IllegalStateException)"))
        assertFalse(f.failures.single().contains("private")); assertFalse(f.pipeline.decoding)
    }
    @Test fun inputFailureRetiresCodecAndReportsSessionFailureOnce() {
        val f=Fixture(); f.pipeline.surface(Any()); f.codecs.single().inputFailure=true
        f.pipeline.frame(byteArrayOf(1),0); f.pipeline.frame(byteArrayOf(1),1)
        assertEquals(1,f.codecs.single().closed); assertEquals(1,f.failures.size)
        assertTrue(f.failures.single().contains("input")); assertFalse(f.pipeline.awaitingRender)
    }
    @Test fun outputFailureRetiresCodecAndReportsSessionFailure() {
        val f=Fixture(); f.pipeline.surface(Any()); f.codecs.single().outputFailure=true
        f.pipeline.drain(); f.pipeline.drain()
        assertEquals(1,f.failures.size); assertTrue(f.failures.single().contains("output")); assertEquals(1,f.codecs.single().closed)
    }
    @Test fun hiddenVideoConsumesWithoutDecoderAndKeepsConfigurationForReturn() {
        val f=Fixture(); val config=byteArrayOf(2)
        f.pipeline.configuration(config); config[0]=9
        f.pipeline.frame(byteArrayOf(1),0); f.pipeline.drain(); f.pipeline.renderTimeout(f.pipeline.epoch)
        assertTrue(f.codecs.isEmpty()); assertTrue(f.failures.isEmpty())
        f.pipeline.surface(Any()); assertArrayEquals(byteArrayOf(2),f.codecs.single().packets.single())
        assertTrue(f.pipeline.awaitingRender)
    }
    @Test fun detachmentAndSurfaceRecreationRejectOldRenderCallbacksAndDeadlines() {
        val f=Fixture(); f.pipeline.surface(Any()); f.pipeline.configuration(byteArrayOf(2))
        val old=f.codecs.single(); val epoch=f.pipeline.epoch
        f.pipeline.surface(null); old.rendered(); f.pipeline.renderTimeout(epoch)
        assertEquals(0,f.rendered); assertTrue(f.failures.isEmpty()); assertEquals(1,old.closed)
        f.pipeline.surface(Any()); old.rendered(); f.pipeline.renderTimeout(epoch)
        assertEquals(0,f.rendered)
        f.codecs.last().rendered(); f.codecs.last().rendered()
        assertEquals(1,f.rendered); assertFalse(f.pipeline.awaitingRender)
        f.pipeline.renderTimeout(f.pipeline.epoch); assertTrue(f.failures.isEmpty())
    }
    @Test fun duplicateSurfaceAndSizeDoNotReinitializeHealthyVideo() {
        val f=Fixture(); val surface=Any(); f.pipeline.surface(surface)
        f.pipeline.surface(surface); f.pipeline.size(1280,720)
        assertEquals(1,f.codecs.size); assertEquals(0,f.codecs.single().closed)
    }
    @Test fun visibleDataWithoutRenderedCallbackTimesOutEvenWithoutSeparateConfig() {
        val f=Fixture(); f.pipeline.surface(Any()); f.pipeline.frame(byteArrayOf(1),0)
        assertTrue(f.pipeline.awaitingRender); f.pipeline.renderTimeout(f.pipeline.epoch)
        assertEquals(1,f.failures.size); assertTrue(f.failures.single().contains("timed out"))
    }
    @Test fun closedPipelineRejectsLateFramesRenderAndTimeoutWithoutFailure() {
        val f=Fixture(); f.pipeline.surface(Any()); f.pipeline.configuration(byteArrayOf(2))
        val codec=f.codecs.single(); f.pipeline.close(); f.pipeline.close()
        codec.rendered(); f.pipeline.frame(byteArrayOf(1),0); f.pipeline.surface(Any()); f.pipeline.renderTimeout(f.pipeline.epoch)
        assertEquals(1,codec.closed); assertEquals(0,f.rendered); assertTrue(f.failures.isEmpty())
    }
    @Test fun unexpectedSizeReportsFailureRatherThanRemainingReady() {
        val f=Fixture(); f.pipeline.surface(Any()); f.pipeline.size(1920,1080)
        assertEquals(1,f.failures.size); assertFalse(f.pipeline.decoding)
    }
    @Test fun visibleNegotiationNeedsActualFrameAndActualRenderInEitherOrder() {
        var ready=0; val milestones=mutableListOf<String>()
        val state=AutoVideoReadiness({ ready++ },milestones::add)
        state.surface(true); state.negotiated(); assertEquals(0,ready)
        state.rendered(); assertEquals(0,ready)
        state.frame(); assertEquals(1,ready)
        state.frame(); state.rendered(); state.negotiated(); assertEquals(1,ready)
        assertTrue(milestones.containsAll(listOf("auto-video-negotiated","auto-video-streaming","auto-video-rendered")))
    }
    @Test fun hiddenNegotiatedStreamingCanConnectWithoutClaimingRenderedVideo() {
        var ready=0; val milestones=mutableListOf<String>()
        val state=AutoVideoReadiness({ ready++ },milestones::add)
        state.frame(); assertEquals(0,ready); state.negotiated(); assertEquals(1,ready)
        assertFalse(milestones.contains("auto-video-rendered"))
        state.surface(true); state.rendered(); assertEquals(1,ready)
    }
    @Test fun leavingHomeWhileNegotiatingDoesNotTreatDetachmentAsFailure() {
        var ready=0
        val state=AutoVideoReadiness({ ready++ },{})
        state.surface(true); state.negotiated(); state.frame(); assertEquals(0,ready)
        state.surface(false); assertEquals(1,ready)
        state.surface(true); state.rendered(); assertEquals(1,ready)
    }
}
