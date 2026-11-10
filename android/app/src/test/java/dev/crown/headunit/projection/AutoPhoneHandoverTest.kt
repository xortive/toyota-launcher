package dev.crown.headunit.projection

import dev.crown.headunit.media.*
import dev.crown.headunit.model.PhoneState
import java.net.*
import org.junit.Assert.*
import org.junit.Test

class AutoPhoneHandoverTest {
    private val oldAddress="12:34:56:78:90:01"
    private val target=AutoDevice(2,"12:34:56:78:90:02","Phone")
    private fun link(ip:String):Pair<Socket,Socket> = ServerSocket(0,1,InetAddress.getByName(ip)).use {server ->
        val client=Socket(InetAddress.getByName(ip),server.localPort).apply {soTimeout=1000}
        server.accept() to client
    }
    private inner class Fixture:AutoCloseable {
        val old=link("127.0.0.1");val next=link("::1")
        val sockets=AutoWirelessSockets().apply {accept(old.first)}
        var bt=BluetoothState(connected=true,phone=PhoneState(phase=2),address=oldAddress,values=mapOf(31 to 1),
            devices=listOf(oldAddress,target.address).associateWith {BtDevice(it,"Phone",true)})
        var calling=false;var available=true;var transferAvailable=true
        var projected:String?=oldAddress
        var discovery=0L;var prepared=0;var started=0;var retireAccepted=true
        val done=mutableListOf<AutoSwitchStatus>();val replies=mutableListOf<AutoSwitchStatus>();val failures=mutableListOf<String>()
        val writes=mutableListOf<Pair<String,()->Boolean>>();val order=mutableListOf<String>()
        var timer:(()->Unit)?=null;var retired:((Boolean)->Unit)?=null
        val actor=AutoPhoneHandover({AutoHandoverInputs(7,available,calling,bt,projected,transferAvailable)},
            {id,_->prepared++;discovery=id;sockets.begin()},
            {address,allowed ->writes.add(address to allowed);true},
            {sockets.rollback()},{clean ->order.add("commit");sockets.commit(clean)},
            {response,done ->if(retireAccepted) {response();order.add("retire");retired=done;true} else false},
            {_,connection ->started++;order.add("start");assertSame(next.first,connection.socket);true},
            {_,job->timer=job},{timer=null},failures::add)
        fun request()=actor.request(7,target,done::add)
        fun offer() {
            assertTrue(sockets.accept(next.first))
            actor.connection(discovery,AutoHandoverConnection(next.first,AutoWifiNetwork("Fixture","fixture-only","192.0.2.1","12:34:56:78:90:AA",0,6)))
        }
        fun ready() {request();bt=bt.copy(address=target.address);actor.inputsChanged();actor.verified(discovery);offer()}
        fun reply(status:AutoSwitchStatus=AutoSwitchStatus.OK)=actor.respond(target.id,status) {replies.add(it);order.add("response")}
        fun finish(clean:Boolean) {if(clean)old.first.close();retired!!.invoke(clean)}
        fun oldWorks() {old.first.getOutputStream().write(42);assertEquals(42,old.second.getInputStream().read())}
        override fun close() {actor.cancel();sockets.clear();old.first.close();old.second.close();next.first.close();next.second.close()}
    }
    @Test fun allReadinessConditionsPrecedeResponseAndCleanRetirementPrecedesNewSession() {Fixture().use {f ->
        f.request();assertTrue(f.done.isEmpty());f.actor.verified(f.discovery);f.offer();assertTrue(f.done.isEmpty())
        f.bt=f.bt.copy(address=target.address);f.actor.inputsChanged();f.actor.inputsChanged()
        assertEquals(listOf(AutoSwitchStatus.OK),f.done);f.oldWorks()
        assertTrue(f.reply());assertEquals(0,f.started);assertEquals(listOf("response","retire"),f.order)
        f.finish(true);assertEquals(1,f.started);assertEquals(listOf("response","retire","commit","start"),f.order)
    }}
    @Test fun timeoutPreservesOldConnectionAndRetiresQueuedTargetWrite() {Fixture().use {f ->
        f.request();val queued=f.writes.single().second;assertTrue(queued())
        f.timer!!.invoke();assertEquals(listOf(AutoSwitchStatus.TIMEOUT),f.done);assertFalse(queued());f.oldWorks()
        assertFalse(f.actor.handles(f.discovery));assertEquals(0,f.started)
    }}
    @Test fun callBeforeCompletionAbortsWithoutRestoringBluetoothDuringTheCall() {Fixture().use {f ->
        f.request();f.bt=f.bt.copy(address=target.address);f.calling=true;f.actor.inputsChanged()
        assertEquals(listOf(AutoSwitchStatus.INTERNAL_ERROR),f.done);assertEquals(1,f.writes.size);f.oldWorks()
    }}
    @Test fun readinessInvalidationBeforeReplyDowngradesWithoutRetiringOldSession() {Fixture().use {f ->
        f.ready();f.calling=true;f.actor.inputsChanged();assertTrue(f.reply())
        assertEquals(listOf(AutoSwitchStatus.INTERNAL_ERROR),f.replies);assertNull(f.retired);f.oldWorks()
    }}
    @Test fun timeoutAfterReadyButBeforeResponseCannotLeakAQueuedSuccess() {Fixture().use {f ->
        f.ready();f.timer!!.invoke();assertTrue(f.reply())
        assertEquals(listOf(AutoSwitchStatus.TIMEOUT),f.replies);assertNull(f.retired);f.oldWorks()
    }}
    @Test fun overlapErrorsAndUnrelatedRepliesDoNotConsumePendingTransfer() {Fixture().use {f ->
        f.ready();val second=mutableListOf<AutoSwitchStatus>();f.actor.request(7,target,second::add)
        assertEquals(listOf(AutoSwitchStatus.MULTIPLE_REQUESTS),second)
        assertFalse(f.actor.respond(999,AutoSwitchStatus.INTERNAL_ERROR) {error("Unrelated response")})
        assertFalse(f.reply(AutoSwitchStatus.MULTIPLE_REQUESTS));assertTrue(f.reply());f.finish(true);assertEquals(1,f.started)
    }}
    @Test fun failedRetirementAndLateCancellationCannotAllocateReplacement() {
        Fixture().use {f ->f.ready();f.reply();f.finish(false);assertEquals(0,f.started);assertTrue(f.next.first.isClosed);assertEquals(1,f.failures.size)}
        Fixture().use {f ->f.ready();f.reply();f.actor.cancel();f.finish(true);assertEquals(0,f.started);assertTrue(f.next.first.isClosed)}
    }
    @Test fun callOrLinkLossAfterResponsePreventsNewSessionEvenAfterCleanRetirement() {
        Fixture().use {f ->f.ready();f.reply();f.calling=true;f.finish(true);assertEquals(0,f.started);assertEquals(1,f.failures.size)}
        Fixture().use {f ->f.ready();f.reply();f.bt=f.bt.copy(address=oldAddress);f.finish(true);assertEquals(0,f.started);assertEquals(1,f.failures.size)}
    }
    @Test fun responseFailureKeepsOldSessionAndRestoreWriteCannotCrossIntoAnotherOperation() {Fixture().use {f ->
        f.ready();f.retireAccepted=false;assertTrue(f.reply());f.oldWorks()
        assertEquals(listOf(AutoSwitchStatus.INTERNAL_ERROR),f.replies)
        val restore=f.writes.last();assertEquals(oldAddress,restore.first);assertTrue(restore.second())
        f.bt=f.bt.copy(address=oldAddress);f.request();assertFalse(restore.second())
    }}
    @Test fun UnsupportedInventoryAndAlreadySelectedPhoneDoNotStartHandover() {Fixture().use {f ->
        f.bt=f.bt.copy(devices=f.bt.devices-target.address);f.request();assertEquals(listOf(AutoSwitchStatus.INVALID_REQUEST),f.done);assertEquals(0,f.prepared)
        f.bt=f.bt.copy(address=target.address,devices=f.bt.devices+(target.address to BtDevice(target.address,"Phone",true)))
        f.projected=target.address;f.request();assertEquals(AutoSwitchStatus.OK,f.done.last());assertEquals(0,f.prepared);f.oldWorks()
    }}
    @Test fun currentHfpTargetDoesNotEstablishCurrentProjectionPeer() {Fixture().use {f ->
        f.bt=f.bt.copy(address=target.address);f.request()
        assertEquals(1,f.prepared);assertTrue(f.done.isEmpty());f.oldWorks()
    }}
    @Test fun relinkingCurrentProjectionPeerWaitsForHfpAndPreservesNativeSession() {Fixture().use {f ->
        f.projected=target.address;f.request();assertEquals(0,f.prepared);assertTrue(f.done.isEmpty())
        assertEquals(target.address,f.writes.single().first);assertTrue(f.writes.single().second())
        f.bt=f.bt.copy(address=target.address);f.actor.inputsChanged();assertEquals(listOf(AutoSwitchStatus.OK),f.done)
        assertTrue(f.reply());assertEquals(listOf(AutoSwitchStatus.OK),f.replies)
        assertNull(f.retired);assertEquals(0,f.started);assertFalse(f.sockets.staging);f.oldWorks()
    }}
    @Test fun relinkTimeoutRestoresPriorHfpRatherThanRetryingTheFailedTarget() {Fixture().use {f ->
        f.projected=target.address;f.request();val queued=f.writes.single().second
        f.bt=f.bt.copy(address=target.address,phone=PhoneState(phase=0));f.timer!!.invoke()
        assertEquals(listOf(AutoSwitchStatus.TIMEOUT),f.done);assertFalse(queued())
        assertEquals(listOf(target.address,oldAddress),f.writes.map {it.first});assertTrue(f.writes.last().second())
        assertFalse(f.sockets.staging);f.oldWorks()
    }}
    @Test fun changedProjectionPeerCannotReceiveQueuedRelinkSuccess() {Fixture().use {f ->
        f.projected=target.address;f.request();f.bt=f.bt.copy(address=target.address);f.actor.inputsChanged()
        f.projected=oldAddress;f.actor.inputsChanged();f.reply()
        assertEquals(listOf(AutoSwitchStatus.INTERNAL_ERROR),f.replies);assertNull(f.retired);assertEquals(1,f.writes.size);f.oldWorks()
    }}
    @Test fun wiredOriginCanRelinkReportedPeerWithoutPreparingOrRetiringProjection() {Fixture().use {f ->
        f.transferAvailable=false;f.projected=target.address;f.request()
        assertEquals(0,f.prepared);assertTrue(f.done.isEmpty());assertTrue(f.writes.single().second())
        f.bt=f.bt.copy(address=target.address);f.actor.inputsChanged();assertTrue(f.reply())
        assertEquals(listOf(AutoSwitchStatus.OK),f.replies);assertNull(f.retired);assertEquals(0,f.started);f.oldWorks()
    }}
    @Test fun wiredOriginCannotSwitchToAnotherPhoneOrInferPeerFromHfp() {
        Fixture().use {f ->
            f.transferAvailable=false;f.bt=f.bt.copy(address=target.address);f.request()
            assertEquals(listOf(AutoSwitchStatus.WIFI_FAILED),f.done);assertEquals(0,f.prepared);assertTrue(f.writes.isEmpty());f.oldWorks()
        }
        Fixture().use {f ->
            f.transferAvailable=false;f.projected=null;f.bt=f.bt.copy(address=target.address);f.request()
            assertEquals(listOf(AutoSwitchStatus.INTERNAL_ERROR),f.done);assertTrue(f.writes.isEmpty());f.oldWorks()
        }
    }
    @Test fun lossOfTransferCapabilityRetiresQueuedWirelessWork() {Fixture().use {f ->
        f.request();val queued=f.writes.single().second;assertTrue(queued())
        f.transferAvailable=false;f.actor.inputsChanged();assertFalse(queued())
        assertEquals(listOf(AutoSwitchStatus.INTERNAL_ERROR),f.done);f.oldWorks()
    }}
}
