package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class NativeReceiverConfigurationTest {
    @Test fun brandingIsAppliedAfterViewportAndBeforeDriverSideAndInitialization() {
        val commands=mutableListOf<Int>()
        NativeReceiverConfiguration({ code,_ -> commands.add(code); if(code==215)0 else 1 },{},
            { commands.add(213); 1 }).configure(intArrayOf(),1)
        assertEquals(listOf(201,220,215,218,213,214,219,223),commands)
    }
    @Test fun brandingRejectionWarnsAndContinuesEssentialReceiverInitialization() {
        val commands=mutableListOf<Int>(); val warnings=mutableListOf<String>()
        NativeReceiverConfiguration({ code,_ -> commands.add(code); if(code==215)0 else 1 },{},
            { commands.add(213); -1 },warnings::add).configure(intArrayOf())
        assertEquals(listOf(201,220,215,218,213,214,219,223),commands)
        assertEquals(listOf("CarPlay branding command 213 failed (IllegalStateException)"),warnings)
    }
    @Test fun brandingExceptionsDoNotLeakPathsOrBlockInitialization() {
        val commands=mutableListOf<Int>(); val warnings=mutableListOf<String>()
        NativeReceiverConfiguration({ code,_ -> commands.add(code); if(code==215)0 else 1 },{},
            { throw SecurityException("/sensitive/filename") },warnings::add).configure(intArrayOf())
        assertTrue(commands.contains(219))
        assertEquals(listOf("CarPlay branding command 213 failed (SecurityException)"),warnings)
    }
    @Test fun usesTheHeadunitDriverSideForBothSides() {
        for(side in 0..1) {
            var actual=-1
            NativeReceiverConfiguration({ code,args -> if(code==214)actual=args.single(); if(code==215)0 else 1 },{}).configure(intArrayOf(),side)
            assertEquals(side,actual)
        }
    }
    @Test fun unknownDriverSettingCannotBeSentToTheReceiver() {
        var sent=false
        try { NativeReceiverConfiguration({ _,_ -> sent=true; 1 },{}).configure(intArrayOf(),2); fail("Expected invalid driver setting") }
        catch(_:IllegalArgumentException) { assertFalse(sent) }
    }
    @Test fun stopAndUninitializeSettleBeforeViewportAndInitialization() {
        val trace=mutableListOf<String>(); val viewport=intArrayOf(1280,632)
        NativeReceiverConfiguration({ code,values ->
            trace.add("$code:${values.joinToString()}")
            if(code==218)assertArrayEquals(viewport,values)
            if(code==215)0 else 1
        },{ delay -> trace.add("wait=$delay") }).configure(viewport)
        assertEquals(listOf("201:0","220:","wait=100","215:","218:1280, 632","214:0","219:","223:0"),trace)
    }
    @Test fun changingNativeStateDuringStopIsCheckedAfterSettle() {
        var idle=false; var configured=false
        NativeReceiverConfiguration({ code,_ ->
            if(code==218)configured=true
            if(code==215 && !idle)3 else if(code==215)0 else 1
        },{ idle=true }).configure(intArrayOf())
        assertTrue(configured)
    }
    @Test fun unsuccessfulStopNeverConfiguresOrStartsReceiver() {
        val commands=mutableListOf<Int>()
        try {
            NativeReceiverConfiguration({ code,_ -> commands.add(code); -1 },{ fail("Must not wait after failed stop") }).configure(intArrayOf())
            fail("Expected native rejection")
        } catch(failure:NativeReceiverSetupException) { assertEquals("command 201",failure.step) }
        assertEquals(listOf(201),commands)
    }
    @Test fun stillBusyReceiverCannotBeReconfiguredAfterSettle() {
        val commands=mutableListOf<Int>()
        try {
            NativeReceiverConfiguration({ code,_ -> commands.add(code); if(code==215)4 else 1 },{}).configure(intArrayOf())
            fail("Expected idle check")
        } catch(failure:NativeReceiverSetupException) { assertEquals("idle verification (215)",failure.step) }
        assertEquals(listOf(201,220,215),commands)
    }
    @Test fun failedInitializationReportsCommandAndStopsConfiguration() {
        val commands=mutableListOf<Int>()
        try {
            NativeReceiverConfiguration({ code,_ -> commands.add(code); when(code) { 215 -> 0; 219 -> throw SecurityException(); else -> 1 } },{}).configure(intArrayOf())
            fail("Expected init failure")
        } catch(failure:NativeReceiverSetupException) {
            assertEquals("command 219",failure.step); assertTrue(failure.cause is SecurityException)
        }
        assertFalse(commands.contains(223))
    }
}
