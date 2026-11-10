package dev.crown.headunit.headunit
import org.junit.Assert.*
import org.junit.Test
class DspSubwooferTest {
    @Test fun levelNeedsObservedBoundedFeedbackIncludingAfterRelatedReset() {
        val s=HeadunitState(connected=true,values=mapOf(1 to 12,26 to 5))
        assertTrue(DspSubwoofer.levelValid(s,intArrayOf(10)));assertFalse(DspSubwoofer.levelValid(s,intArrayOf(11)))
        assertFalse(DspSubwoofer.levelValid(s.copy(values=s.values-26),intArrayOf(5)))
        assertNull(DspSubwoofer.level(s.apply(26,intArrayOf(11))))
        assertFalse(DspSubwoofer.levelValid(DspEffects.previewReset(s,4),intArrayOf(5)))
    }
    @Test fun amplifierNeedsActualCallbackThirteenAndDoesNotUseStoredSubwooferFlag() {
        val s=HeadunitState(connected=true,values=mapOf(1 to 13,38 to 1))
        assertNull(DspSubwoofer.amplifier(s));assertFalse(DspSubwoofer.amplifierValid(s,intArrayOf(0)))
        val known=s.apply(13,intArrayOf(1));assertEquals(1,DspSubwoofer.amplifier(known))
        assertTrue(DspSubwoofer.amplifierValid(known,intArrayOf(0)));assertFalse(DspSubwoofer.amplifierValid(known,intArrayOf(2)))
        assertNull(DspSubwoofer.amplifier(known.apply(13,intArrayOf(2))))
        assertNull(DspSubwoofer.amplifier(known.apply(1,intArrayOf(14))))
        assertEquals(1,DspSubwoofer.amplifier(known.apply(1,intArrayOf(14)).apply(13,intArrayOf(1))))
    }
    @Test fun c7738KeepsItsTwoFiltersSeparateAndUsesHzForBoth() {
        val s=HeadunitState(connected=true).apply(1,intArrayOf(13)).apply(27,intArrayOf(0,80)).apply(27,intArrayOf(256,120))
        assertEquals(mapOf(0 to 80,256 to 120),s.subFilters);assertNull(s.subLowPass)
        assertTrue(DspSubwoofer.valid(s,intArrayOf(0,250)));assertTrue(DspSubwoofer.valid(s,intArrayOf(256,200)))
        assertFalse(DspSubwoofer.valid(s,intArrayOf(256,201)));assertFalse(DspSubwoofer.valid(s,intArrayOf(0,19)))
        assertFalse(DspSubwoofer.valid(s,intArrayOf(65568,120)))
    }
    @Test fun missingInvalidOrChangedProfileCannotReuseCutoffFeedback() {
        val s=HeadunitState(connected=true).apply(1,intArrayOf(13)).apply(27,intArrayOf(0,80))
        assertFalse(DspSubwoofer.valid(s,intArrayOf(256,100)))
        assertNull(s.apply(27,intArrayOf(0,251)).subFilters[0]);assertEquals(s,s.apply(27,intArrayOf(0)));assertEquals(s,s.apply(27,intArrayOf(1)))
        assertTrue(s.apply(1,intArrayOf(12)).subFilters.isEmpty());assertFalse(DspSubwoofer.valid(s.copy(connected=false),intArrayOf(0,80)))
        assertFalse(DspSubwoofer.valid(s.copy(values=mapOf(1 to 14)),intArrayOf(0,80)))
    }
    @Test fun du561DoesNotInventBypassWhileC7604RetainsItsVerifiedZeroSentinel() {
        val du=HeadunitState(connected=true).apply(1,intArrayOf(12)).apply(27,intArrayOf(0,200))
        assertTrue(DspSubwoofer.valid(du,intArrayOf(0,20)));assertFalse(DspSubwoofer.valid(du,intArrayOf(0,0)))
        assertFalse(DspSubwoofer.valid(du,intArrayOf(256,100)))
        val c=HeadunitState(connected=true).apply(1,intArrayOf(11)).apply(27,intArrayOf(0,0))
        assertTrue(DspSubwoofer.valid(c,intArrayOf(0,0)));assertEquals(0,c.subLowPass)
    }
}
