package dev.crown.headunit.projection

import dev.crown.headunit.media.*
import org.junit.Assert.*
import org.junit.Test

class AutoBondInventoryTest {
    private val local="12:34:56:78:90:AA"
    private val a="12:34:56:78:90:01"
    private val b="12:34:56:78:90:02"
    private val fyt=BluetoothState(connected=true,localAddress=local,devices=mapOf(a to BtDevice(a,"Saved name",true),b to BtDevice(b,"Removed name",true)))
    @Test fun matchingAdapterUsesCurrentFrameworkBondsAndDropsStaleVendorRecords() {
        val result=AutoDeviceInventory.reconcile(fyt,AutoBondRoster(true,local.lowercase(),listOf(BtDevice(a,"",true))))
        assertTrue(result.complete);assertEquals(listOf(a),result.devices.map {it.address})
        assertEquals("Saved name",result.devices.single().name)
        assertSame(fyt,result.control)
    }
    @Test fun differentAdaptersRemainSeparatePartialAuthorities() {
        val other="12:34:56:78:90:03"
        val result=AutoDeviceInventory.reconcile(fyt,AutoBondRoster(true,"12:34:56:78:90:BB",listOf(BtDevice(other,"Framework phone",true))))
        assertFalse(result.complete);assertEquals(setOf(a,b,other),result.devices.map {it.address}.toSet())
        assertFalse(AutoDeviceInventory.reconcile(fyt.copy(connected=false),AutoBondRoster(true,local,listOf(BtDevice(other,"Framework phone",true)))).control.connected)
    }
    @Test fun confirmedEmptySharedRosterDiffersFromReadFailureAndMaskedIdentity() {
        val empty=AutoDeviceInventory.reconcile(fyt,AutoBondRoster(true,local))
        assertTrue(empty.complete);assertTrue(empty.devices.isEmpty())
        val unknown=AutoDeviceInventory.reconcile(fyt,AutoBondRoster())
        assertFalse(unknown.complete);assertEquals(2,unknown.devices.size)
        for(mask in listOf("02:00:00:00:00:00","00:00:00:00:00:00","FF:FF:FF:FF:FF:FF")) {
            assertFalse(AutoDeviceInventory.reconcile(fyt.copy(localAddress=mask),AutoBondRoster(true,mask)).complete)
        }
    }
    @Test fun timeoutDoesNotReplaceLiveReadAndLateResultDoesNotBecomeKnown() {
        val io=mutableListOf<()->Unit>();val owner=mutableListOf<()->Unit>();val timers=mutableListOf<()->Unit>();val results=mutableListOf<AutoBondRoster>()
        val refresh=AutoBondRefresh({io.add(it)},{owner.add(it)},{_,job->timers.add(job)},{timers.clear()},
            {AutoBondRoster(true,local)},results::add)
        assertTrue(refresh.refresh());assertFalse(refresh.refresh());assertEquals(1,io.size)
        timers.single()();assertFalse(results.last().known)
        assertFalse(refresh.refresh());assertEquals(1,io.size)
        io.removeAt(0)();owner.removeAt(0)();assertFalse(results.last().known)
        assertTrue(refresh.refresh());io.removeAt(0)();owner.removeAt(0)();assertTrue(results.last().known)
    }
    @Test fun closeRetiresAlreadyQueuedCompletionAndTimer() {
        val io=mutableListOf<()->Unit>();val owner=mutableListOf<()->Unit>();val timers=mutableListOf<()->Unit>();val results=mutableListOf<AutoBondRoster>()
        val refresh=AutoBondRefresh({io.add(it)},{owner.add(it)},{_,job->timers.add(job)},{timers.clear()},
            {AutoBondRoster(true,local)},results::add)
        refresh.refresh();io.single()();val staleTimer=timers.single()
        refresh.close();owner.single()();staleTimer()
        assertEquals(1,results.size);assertFalse(results.single().known);assertFalse(refresh.refresh())
    }
}
