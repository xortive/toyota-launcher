package dev.crown.headunit.projection

import java.lang.reflect.InvocationTargetException
import org.junit.Assert.*
import org.junit.Test

class NativeReceiverSupervisionTest {
    private class Factory {
        val properties=mutableMapOf("sys.fyt.carplay" to "1","sys.lsec.cp.mode" to "normal")
        val trace=mutableListOf<String>()
        var denied=false
        var interrupted=false
        val startup=FactoryReceiverStartup({ key,default -> properties[key] ?: default },{ key,value ->
            if(denied)throw InvocationTargetException(SecurityException("private device details"))
            trace.add("$key=$value"); properties[key]=value
        },{ delay -> trace.add("wait=$delay"); if(interrupted)throw InterruptedException() })
    }
    @Test fun absentReceiverUsesFactorySequenceThenRechecksAt800ms() {
        val factory=Factory(); var receiver:String?=null
        val supervisor=NativeReceiverSupervision({ receiver },factory.startup::request)
        val first=supervisor.check() as NativeReceiverLookup.Recheck
        assertEquals(800L,first.delayMs)
        assertEquals(listOf("sys.fyt.carplay=0","wait=20","sys.fyt.carplay=1"),factory.trace)
        receiver="native Binder"
        assertEquals(NativeReceiverLookup.Ready(receiver),supervisor.check())
        assertEquals(3,factory.trace.size)
    }
    @Test fun stillAbsentRetriggersAtFactoryCadenceWithoutOldTenSecondThrottle() {
        val factory=Factory()
        val supervisor=NativeReceiverSupervision<String>({ null },factory.startup::request)
        var virtualTime=0L
        repeat(4) { virtualTime+=(supervisor.check() as NativeReceiverLookup.Recheck).delayMs }
        assertEquals(3200L,virtualTime)
        assertEquals(4,factory.trace.count { it=="sys.fyt.carplay=1" })
    }
    @Test fun existingReceiverDoesNotWriteProperties() {
        val factory=Factory()
        assertEquals(NativeReceiverLookup.Ready("healthy"),NativeReceiverSupervision({ "healthy" },factory.startup::request).check())
        assertTrue(factory.trace.isEmpty())
    }
    @Test fun cancellationDuringLookupDoesNotBootstrapOrScheduleStaleAttempt() {
        val factory=Factory(); var active=true
        val result=NativeReceiverSupervision<String>({ active=false; null },factory.startup::request,{ active }).check()
        assertEquals(NativeReceiverLookup.Canceled,result); assertTrue(factory.trace.isEmpty())
    }
    @Test fun factoryDisabledAndAlternateModeDoNotTakeOverOrSchedule() {
        for((key,value) in listOf("sys.fyt.carplay" to "0","sys.lsec.cp.mode" to "z-link")) {
            val factory=Factory(); factory.properties[key]=value
            val result=NativeReceiverSupervision<String>({ null },factory.startup::request).check()
            assertTrue(result is NativeReceiverLookup.Failed)
            assertTrue((result as NativeReceiverLookup.Failed).message.contains(key))
            assertTrue(factory.trace.isEmpty())
        }
    }
    @Test fun failedBinderAccessDoesNotRestartAndDoesNotExposeExceptionPayload() {
        val factory=Factory()
        val result=NativeReceiverSupervision<String>({ throw InvocationTargetException(SecurityException("phone identifier")) },factory.startup::request).check()
        assertTrue(result is NativeReceiverLookup.Failed)
        assertTrue((result as NativeReceiverLookup.Failed).message.contains("Binder lookup failed (SecurityException)"))
        assertFalse(result.message.contains("phone identifier")); assertTrue(factory.trace.isEmpty())
    }
    @Test fun deniedStartupIsActionableAndNotAnAcceptedRecheck() {
        val factory=Factory(); factory.denied=true
        val result=NativeReceiverSupervision<String>({ null },factory.startup::request).check()
        assertTrue(result is NativeReceiverLookup.Failed)
        assertTrue((result as NativeReceiverLookup.Failed).message.contains("startup property access failed (SecurityException)"))
        assertFalse(result.message.contains("private device details"))
    }
    @Test fun interruptedWaitStillRestoresFactoryEnableProperty() {
        val factory=Factory(); factory.interrupted=true
        assertEquals(NativeReceiverStartupResult.Requested,factory.startup.request())
        assertEquals("1",factory.properties["sys.fyt.carplay"])
        assertEquals(listOf("sys.fyt.carplay=0","wait=20","sys.fyt.carplay=1"),factory.trace)
    }
}
