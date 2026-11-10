package dev.crown.headunit.projection

import dev.crown.headunit.media.*
import dev.crown.headunit.model.PhoneState
import org.junit.Assert.*
import org.junit.Test

class AutoDeviceRequestsTest {
    private val a="12:34:56:78:90:01"
    private val b="12:34:56:78:90:02"
    private fun state()=BluetoothState(connected=true,values=mapOf(31 to 1),address=b,phone=PhoneState(phase=2),
        devices=mapOf(a to BtDevice(a,"Same name",true),b to BtDevice(b,"Same name",true)))
    private fun inventory(state:BluetoothState)=AutoDeviceInventory(state,if(state.connected)state.devices.values.toList() else emptyList(),state.connected)
    @Test fun stableIdsDisambiguateNamesAndSurviveReorderingWithoutReusingRemovedIds() {
        val catalog=AutoDeviceCatalog();val first=catalog.list(inventory(state())).devices
        assertEquals(listOf(a,b),first.map {it.address});assertNotEquals(first[0].id,first[1].id)
        assertNotEquals(first[0].name,first[1].name)
        val reordered=state().copy(devices=state().devices.toList().reversed().toMap())
        assertEquals(first,catalog.list(inventory(reordered)).devices)
        assertNull(catalog.resolve(first[0].id,inventory(state().copy(devices=mapOf(b to state().devices.getValue(b))))))
        assertEquals(a,catalog.resolve(first[0].id,inventory(state()))!!.address)
        catalog.retire();assertNull(catalog.resolve(first[0].id,inventory(state())))
    }
    @Test fun discoveryIsNotPairingAndUnknownInventoryIsNotAConfirmedEmptyFinalList() {
        val catalog=AutoDeviceCatalog()
        assertFalse(catalog.list(inventory(state().copy(connected=false))).final)
        val discovered=state().copy(devices=mapOf(a to BtDevice(a,"Unpaired",false)))
        assertTrue(catalog.list(inventory(discovered)).devices.isEmpty());assertTrue(catalog.list(inventory(discovered)).final)
        assertNull(catalog.resolve(1,inventory(discovered)))
    }
    @Test fun allCandidatesBeyond64KeepUnicodeWholeAndFinishKnownInventory() {
        val phones=(0..64).associate { index ->
            val address="12:34:56:78:91:%02X".format(index)
            address to BtDevice(address,"😀".repeat(140)+"\u0000",true)
        }
        val list=AutoDeviceCatalog().list(inventory(state().copy(devices=phones)))
        assertEquals(65,list.devices.size);assertTrue(list.final)
        assertTrue(list.devices.all {it.name.codePointCount(0,it.name.length)==128 && '\u0000' !in it.name})
    }
    private inner class Scene {
        var state=state();var active=true;var calling=false
        val lists=mutableListOf<AutoDeviceList>();val replies=mutableListOf<Pair<AutoSwitchRequest,AutoSwitchStatus>>()
        val jobs=mutableListOf<()->Unit>();var transferCount=0;var completion:((AutoSwitchStatus)->Unit)?=null
        val lane=AutoDeviceRequests({inventory(state)},{active},{calling},{jobs.add(it)},lists::add,
            {request,status->replies.add(request to status)},{_,done->transferCount++;completion=done},{})
        fun request(id:Int)=AutoSwitchRequest(id,"Same name",Any())
        fun drain() {while(jobs.isNotEmpty())jobs.removeAt(0)()}
    }
    @Test fun unissuedIdCallUnknownPowerAndDisabledBluetoothNeverStartTransfer() {
        val s=Scene();s.lane.request(s.request(1));assertEquals(AutoSwitchStatus.INVALID_REQUEST,s.replies.last().second)
        s.lane.list();val id=s.lists.last().devices.first().id
        s.calling=true;s.lane.request(s.request(id));assertEquals(AutoSwitchStatus.INTERNAL_ERROR,s.replies.last().second)
        s.calling=false;s.state=s.state.copy(values=emptyMap());s.lane.request(s.request(id));assertEquals(AutoSwitchStatus.INTERNAL_ERROR,s.replies.last().second)
        s.state=s.state.copy(values=mapOf(31 to 0));s.lane.request(s.request(id));assertEquals(AutoSwitchStatus.BT_CLOSED_BEFORE_START,s.replies.last().second)
        assertEquals(0,s.transferCount)
    }
    @Test fun overlappingRequestAndUnconfirmedCompletionCannotReportSuccess() {
        val s=Scene();s.lane.list();val request=s.request(s.lists.last().devices.first().id)
        s.lane.request(request);s.lane.request(request)
        assertEquals(1,s.transferCount);assertEquals(AutoSwitchStatus.MULTIPLE_REQUESTS,s.replies.last().second)
        s.completion!!(AutoSwitchStatus.OK);s.drain()
        assertEquals(AutoSwitchStatus.INTERNAL_ERROR,s.replies.last().second);assertSame(request,s.replies.last().first)
        s.lane.request(request);s.state=s.state.copy(address=a);s.calling=true;s.completion!!(AutoSwitchStatus.OK);s.drain()
        assertEquals(AutoSwitchStatus.INTERNAL_ERROR,s.replies.last().second)
        s.calling=false;s.lane.request(request);s.completion!!(AutoSwitchStatus.OK);s.drain()
        assertEquals(AutoSwitchStatus.OK,s.replies.last().second)
        s.completion!!(AutoSwitchStatus.OK);s.drain();assertEquals(4,s.replies.size)
    }
    @Test fun removedTargetAndRetiredQueuedCompletionCannotActOnReplacementSession() {
        val s=Scene();s.lane.list();val id=s.lists.last().devices.first().id
        s.lane.request(s.request(id));s.state=s.state.copy(address=a,devices=emptyMap())
        s.completion!!(AutoSwitchStatus.OK);s.drain();assertEquals(AutoSwitchStatus.INTERNAL_ERROR,s.replies.last().second)
        s.state=state();s.lane.list();s.lane.request(s.request(id));s.completion!!(AutoSwitchStatus.OK)
        s.lane.retire();s.drain();assertEquals(1,s.replies.size)
    }
}
