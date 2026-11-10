package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class ProjectionCoordinatorTest {
    @Test fun autoHandoverWaitsForNewSessionReadinessAndRenewsBoundedDeadlines() {
        val r=Rig();r.start();r.ready();r.send(ProjectionEvent.AutoVerified(r.id));r.send(ProjectionEvent.HotspotReady(r.id))
        r.send(ProjectionEvent.Connected(r.id));assertTrue(r.state.connected)
        val attempt=r.id;val teardowns=r.effects.count {it is ProjectionEffect.Teardown}
        r.send(ProjectionEvent.AutoHandover(attempt))
        assertEquals(ProjectionPhase.NEGOTIATING,r.state.phase);assertFalse(r.state.connected);assertEquals(attempt,r.id)
        assertEquals(teardowns,r.effects.count {it is ProjectionEffect.Teardown})
        assertTrue(r.timers.containsKey(ProjectionTimer.PROGRESS));assertTrue(r.timers.containsKey(ProjectionTimer.CAP))
        r.send(ProjectionEvent.Connected(attempt));assertTrue(r.state.connected);assertTrue(r.timers.isEmpty())
    }
    @Test fun staleAndWrongTransportHandoverEventsCannotDisruptConnection() {
        val r=Rig();r.start(ProjectionTransport.AUTO_USB);r.send(ProjectionEvent.Progress(r.id,"ready"));r.send(ProjectionEvent.Connected(r.id))
        assertTrue(r.state.connected)
        val state=r.state;r.send(ProjectionEvent.AutoHandover(r.id));r.send(ProjectionEvent.AutoHandover(r.id-1));assertEquals(state,r.state)
    }
    @Test fun androidAutoPairingAdviceIsAttemptBoundAndDoesNotTakeSessionOwnership() {
        val r=Rig();r.start(ProjectionTransport.AUTO_USB)
        val timers=r.timers.toMap();val effects=r.effects.size
        r.send(ProjectionEvent.AutoPhoneNotice(r.id,AutoPairingReadiness.SETUP))
        assertEquals(AutoPairingReadiness.SETUP,r.state.phoneMessage)
        assertEquals(timers,r.timers);assertEquals(effects,r.effects.size)
        r.send(ProjectionEvent.Progress(r.id,"auto-prepared"));r.send(ProjectionEvent.Connected(r.id));assertTrue(r.state.connected)
        r.send(ProjectionEvent.AutoPhoneNotice(r.id,null));assertEquals("Android Auto connected",r.state.message)
        r.send(ProjectionEvent.AutoPhoneNotice(r.id-1,"Stale"));assertNull(r.state.phoneMessage)
        val car=Rig();car.start();car.send(ProjectionEvent.AutoPhoneNotice(car.id,"Wrong transport"));assertNull(car.state.phoneMessage)
    }
    private class Rig(timing:ProjectionTiming=ProjectionTiming()) {
        var time=0L
        val effects=mutableListOf<ProjectionEffect>()
        val states=mutableListOf<ProjectionState>()
        val timers=mutableMapOf<ProjectionTimer,Pair<Long,ProjectionEvent.Timeout>>()
        val coordinator=ProjectionCoordinator({ time },{ effect ->
            effects.add(effect)
            when(effect) {
                is ProjectionEffect.Schedule -> timers[effect.timer]=(time+effect.delayMs) to ProjectionEvent.Timeout(effect.attempt,effect.timer)
                is ProjectionEffect.Cancel -> timers.remove(effect.timer)
                ProjectionEffect.CancelAll -> timers.clear()
                else -> Unit
            }
        },{ states.add(it) },timing)
        val state get()=coordinator.state
        val id get()=state.attempt
        var inputs=ProjectionInputs(true,false,true,"phone-a")
        fun send(event:ProjectionEvent)=coordinator.accept(event)
        fun start(transport:ProjectionTransport=ProjectionTransport.NONE) { inputs=inputs.copy(wired=transport); send(ProjectionEvent.Inputs(inputs)) }
        fun ready()=send(ProjectionEvent.ReceiverReady(id))
        fun wifi() { send(ProjectionEvent.WirelessRequest(id)); send(ProjectionEvent.HotspotReady(id)); send(ProjectionEvent.WifiConfigured(id)) }
        fun advance(ms:Long) {
            val end=time+ms
            while(true) {
                val next=timers.entries.filter { it.value.first<=end }.minByOrNull { it.value.first } ?: break
                time=next.value.first; val event=next.value.second; timers.remove(next.key); send(event)
            }
            time=end
        }
        fun stopped(clean:Boolean=true)=send(ProjectionEvent.Stopped(id,clean))
    }
    @Test fun permanentFailureStaysFailedWithoutStartingOrRetainingRecoveryWindow() {
        listOf(false,true).forEach { duringRecovery ->
            val r=connectedCarplay()
            if(duringRecovery) {
                r.send(ProjectionEvent.Failed(r.id,"Disconnected")); r.stopped(); r.advance(10000); r.ready()
                assertTrue(r.timers.containsKey(ProjectionTimer.RECOVERY))
            }
            r.send(ProjectionEvent.Failed(r.id,"Required capability unavailable",false)); r.stopped()
            val failed=r.state
            assertEquals(ProjectionPhase.FAILED,failed.phase)
            assertFalse(failed.failure!!.recoverable); assertFalse(r.timers.containsKey(ProjectionTimer.RECOVERY))
            r.advance(120000); r.send(ProjectionEvent.Timeout(r.id,ProjectionTimer.RECOVERY))
            r.send(ProjectionEvent.Inputs(r.inputs)); r.send(ProjectionEvent.WirelessRequest(r.id))
            assertEquals(failed,r.state); assertTrue(r.timers.isEmpty())
        }
    }
    @Test fun androidAutoClaimCancelsCarplayRecoveryDeadline() {
        val r=connectedCarplay()
        r.send(ProjectionEvent.Failed(r.id,"Disconnected")); r.stopped(); r.advance(10000); r.ready()
        assertTrue(r.timers.containsKey(ProjectionTimer.RECOVERY))
        r.send(ProjectionEvent.AutoVerified(r.id)); r.send(ProjectionEvent.HotspotReady(r.id))
        assertEquals(ProjectionTransport.AUTO_WIFI,r.state.transport)
        assertFalse(r.timers.containsKey(ProjectionTimer.RECOVERY))
        r.advance(20000); r.send(ProjectionEvent.Timeout(r.id,ProjectionTimer.RECOVERY))
        assertEquals(ProjectionPhase.NEGOTIATING,r.state.phase)
        assertEquals(ProjectionTransport.AUTO_WIFI,r.state.transport)
    }
    @Test fun expiryBetweenAttemptsRestoresWithoutAnotherNativeStop() {
        val r=connectedCarplay()
        r.send(ProjectionEvent.Failed(r.id,"Disconnected")); r.stopped(); r.advance(29500)
        r.send(ProjectionEvent.Failed(r.id,"Retry failed")); r.stopped()
        assertEquals(ProjectionPhase.RETRYING,r.state.phase)
        val stops=r.effects.count { it is ProjectionEffect.Teardown }
        r.advance(500)
        assertEquals(ProjectionPhase.IDLE,r.state.phase)
        assertEquals(stops,r.effects.count { it is ProjectionEffect.Teardown })
        assertEquals(ProjectionEffect.Restore,r.effects.last()); assertTrue(r.timers.isEmpty())
    }
    @Test fun explicitRetryWhileExpiryTeardownRunsWaitsForCleanOwnership() {
        val r=connectedCarplay()
        r.send(ProjectionEvent.Failed(r.id,"Disconnected")); r.stopped(); r.advance(30000)
        assertEquals(ProjectionPhase.STOPPING,r.state.phase)
        val old=r.id
        r.send(ProjectionEvent.Retry)
        assertEquals(ProjectionPhase.STOPPING,r.state.phase)
        r.stopped()
        assertTrue(r.id>old); assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
        assertFalse(r.timers.containsKey(ProjectionTimer.RECOVERY))
        r.send(ProjectionEvent.Stopped(old,true)); r.send(ProjectionEvent.Connected(old))
        assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
    }
    private fun connectedCarplay():Rig=Rig().also {
        it.start(); it.ready(); it.wifi(); it.advance(800); it.send(ProjectionEvent.Connected(it.id))
        assertTrue(it.state.connected)
    }
    private fun expiredCarplay():Rig=connectedCarplay().also {
        it.send(ProjectionEvent.Failed(it.id,"CarPlay transport disconnected")); it.stopped()
        it.advance(30000); it.stopped()
        assertEquals(ProjectionPhase.IDLE,it.state.phase)
    }
    @Test fun transientCarplayDisconnectRecoversAndNextDisconnectGetsFreshWindow() {
        val r=connectedCarplay()
        r.send(ProjectionEvent.Failed(r.id,"Video EOF"))
        val deadline=r.timers.getValue(ProjectionTimer.RECOVERY).first
        r.stopped(); r.advance(10000); r.ready(); r.wifi(); r.advance(800)
        r.send(ProjectionEvent.Connected(r.id))
        assertTrue(r.state.connected); assertFalse(r.timers.containsKey(ProjectionTimer.RECOVERY))
        r.advance(30000); assertTrue(r.state.connected)
        r.send(ProjectionEvent.Failed(r.id,"CarPlay transport disconnected"))
        assertEquals(r.time+30000,r.timers.getValue(ProjectionTimer.RECOVERY).first)
        assertTrue(r.timers.getValue(ProjectionTimer.RECOVERY).first>deadline)
    }
    @Test fun carplayRecoveryDeadlineSpansAttemptsAndRestoresWifiAfterCleanStop() {
        val r=connectedCarplay()
        r.send(ProjectionEvent.Failed(r.id,"Video EOF")); val first=r.id
        val deadline=r.timers.getValue(ProjectionTimer.RECOVERY).first
        r.stopped(); r.advance(10000); r.ready()
        r.send(ProjectionEvent.Failed(r.id,"Native recovery timed out")); r.stopped(); r.advance(1000); r.ready()
        assertTrue(r.id>first+1)
        repeat(3) { r.send(ProjectionEvent.WirelessRequest(r.id)); r.advance(1000) }
        r.send(ProjectionEvent.HotspotReady(r.id)); r.send(ProjectionEvent.WifiConfigured(r.id))
        assertEquals(deadline,r.timers.getValue(ProjectionTimer.RECOVERY).first)
        r.advance(deadline-r.time)
        assertEquals(ProjectionPhase.STOPPING,r.state.phase)
        assertFalse(r.effects.filterIsInstance<ProjectionEffect.Teardown>().last().keepWifiDisabled)
        r.stopped()
        assertEquals(ProjectionPhase.IDLE,r.state.phase); assertNull(r.state.failure)
        assertEquals(ProjectionEffect.Restore,r.effects.last()); assertTrue(r.timers.isEmpty())
    }
    @Test fun expiredRecoveryIgnoresUnchangedInputsNativeEchoAndLostPhoneIdentity() {
        val r=expiredCarplay(); val attempt=r.id; val count=r.effects.size
        repeat(3) {
            r.send(ProjectionEvent.Inputs(r.inputs))
            r.send(ProjectionEvent.WirelessRequest(attempt))
            r.send(ProjectionEvent.HotspotControl(attempt,true))
        }
        r.send(ProjectionEvent.Inputs(r.inputs.copy(phoneKey=null)))
        r.send(ProjectionEvent.Inputs(r.inputs))
        r.advance(120000)
        assertEquals(ProjectionPhase.IDLE,r.state.phase); assertEquals(attempt,r.id)
        assertEquals(count,r.effects.size)
    }
    @Test fun expiredRecoveryResumesOnExplicitRetryOrRealAttachment() {
        listOf("retry","bluetooth","phone","wired","selection").forEach { reason ->
            val r=expiredCarplay(); val old=r.id
            when(reason) {
                "retry" -> r.send(ProjectionEvent.Retry)
                "bluetooth" -> {
                    r.send(ProjectionEvent.Inputs(r.inputs.copy(bluetoothLinked=false)))
                    assertEquals(ProjectionPhase.IDLE,r.state.phase)
                    r.send(ProjectionEvent.Inputs(r.inputs))
                }
                "phone" -> r.send(ProjectionEvent.Inputs(r.inputs.copy(phoneKey="phone-b")))
                "wired" -> r.send(ProjectionEvent.Inputs(r.inputs.copy(wired=ProjectionTransport.CARPLAY_USB)))
                else -> {
                    r.send(ProjectionEvent.Inputs(r.inputs.copy(selected=false)))
                    r.send(ProjectionEvent.Inputs(r.inputs))
                }
            }
            assertEquals(reason,ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
            assertTrue(reason,r.id>old); assertFalse(r.timers.containsKey(ProjectionTimer.RECOVERY))
            r.send(ProjectionEvent.Timeout(old,ProjectionTimer.RECOVERY))
            assertEquals(reason,ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
        }
    }
    @Test fun expiryDuringTeardownCancelsRetryWithoutDuplicatingTeardown() {
        val r=connectedCarplay()
        r.send(ProjectionEvent.Failed(r.id,"Disconnected")); r.stopped(); r.advance(29000)
        r.send(ProjectionEvent.Failed(r.id,"Second attempt failed"))
        val stops=r.effects.count { it is ProjectionEffect.Teardown }
        r.advance(1000); r.stopped()
        assertEquals(stops,r.effects.count { it is ProjectionEffect.Teardown })
        assertEquals(ProjectionPhase.IDLE,r.state.phase); assertEquals(ProjectionEffect.Restore,r.effects.last())
        r.send(ProjectionEvent.Timeout(r.id,ProjectionTimer.RETRY))
        assertEquals(ProjectionPhase.IDLE,r.state.phase)
    }
    @Test fun stopAndExplicitRetryCancelOldRecoveryDeadline() {
        val r=connectedCarplay()
        r.send(ProjectionEvent.Failed(r.id,"Disconnected")); val old=r.id
        r.send(ProjectionEvent.Stop); r.stopped(); r.advance(30000)
        assertEquals(ProjectionPhase.IDLE,r.state.phase)
        r.send(ProjectionEvent.Retry)
        r.send(ProjectionEvent.Timeout(old,ProjectionTimer.RECOVERY))
        assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
        assertFalse(r.timers.containsKey(ProjectionTimer.RECOVERY))
    }
    @Test fun alreadyLinkedPhoneGetsDelayedFactoryBluetoothReplayWithoutFakeProgress() {
        val r=Rig(); r.start(); r.ready()
        val deadline=r.timers[ProjectionTimer.PROGRESS]
        r.advance(899); assertFalse(r.effects.any { it is ProjectionEffect.SyncCarplayBluetooth })
        r.advance(1); assertEquals(listOf(ProjectionEffect.SyncCarplayBluetooth(r.id)),r.effects.filterIsInstance<ProjectionEffect.SyncCarplayBluetooth>())
        assertEquals(ProjectionPhase.WAITING_FOR_PHONE,r.state.phase)
        assertEquals(deadline,r.timers[ProjectionTimer.PROGRESS])
        assertFalse(r.effects.any { it is ProjectionEffect.OpenHotspot })
        // Native 226 replays an already-cached capability instead of waiting for a fresh UUID list.
        r.send(ProjectionEvent.WirelessRequest(r.id))
        assertEquals(ProjectionPhase.PREPARING_WIFI,r.state.phase)
        assertEquals(1,r.effects.count { it is ProjectionEffect.OpenHotspot })
        r.advance(2000); assertEquals(1,r.effects.count { it is ProjectionEffect.SyncCarplayBluetooth })
    }
    @Test fun bluetoothIdentityChangesCoalesceAtFactoryDelay() {
        val r=Rig(); r.start(); r.ready(); r.advance(400)
        r.send(ProjectionEvent.BluetoothInputsChanged(r.id)); r.advance(500)
        r.send(ProjectionEvent.BluetoothInputsChanged(r.id)); r.advance(599)
        assertFalse(r.effects.any { it is ProjectionEffect.SyncCarplayBluetooth })
        r.advance(1); assertEquals(1,r.effects.count { it is ProjectionEffect.SyncCarplayBluetooth })
    }
    @Test fun cleanRetryReplaysEvenUnchangedBluetoothIdentity() {
        val r=Rig(); r.start(); r.ready(); r.advance(900)
        val first=r.id
        r.send(ProjectionEvent.Failed(first,"No wireless request")); r.stopped(); r.advance(1000); r.ready()
        r.advance(900)
        assertEquals(listOf(first,r.id),r.effects.filterIsInstance<ProjectionEffect.SyncCarplayBluetooth>().map { it.attempt })
        r.send(ProjectionEvent.Timeout(first,ProjectionTimer.BLUETOOTH_SYNC))
        assertEquals(2,r.effects.count { it is ProjectionEffect.SyncCarplayBluetooth })
    }
    @Test fun bluetoothReplayIsCanceledByChoiceCallOrAndroidAutoClaim() {
        listOf("bluetooth","call","android-auto").forEach { reason ->
            val r=Rig(); r.start(); r.ready()
            when(reason) {
                "bluetooth"->r.send(ProjectionEvent.Inputs(r.inputs.copy(selected=false)))
                "call"->r.send(ProjectionEvent.Inputs(r.inputs.copy(calling=true)))
                else->r.send(ProjectionEvent.AutoVerified(r.id))
            }
            r.send(ProjectionEvent.Timeout(r.id,ProjectionTimer.BLUETOOTH_SYNC)); r.advance(900)
            assertFalse(reason,r.effects.any { it is ProjectionEffect.SyncCarplayBluetooth })
        }
    }
    @Test fun bluetoothReconnectSchedulesReplayButUnrelatedInputsDoNot() {
        val r=Rig(); r.inputs=r.inputs.copy(bluetoothLinked=false); r.start(); r.ready()
        assertFalse(r.timers.containsKey(ProjectionTimer.BLUETOOTH_SYNC))
        r.inputs=r.inputs.copy(bluetoothLinked=true); r.send(ProjectionEvent.Inputs(r.inputs)); r.advance(599)
        r.send(ProjectionEvent.Inputs(r.inputs)); r.advance(1)
        assertEquals(1,r.effects.count { it is ProjectionEffect.SyncCarplayBluetooth })
        r.send(ProjectionEvent.Inputs(r.inputs)); r.advance(900)
        assertEquals(1,r.effects.count { it is ProjectionEffect.SyncCarplayBluetooth })
    }
    @Test fun wiredAndAdoptedSessionsNeverScheduleWirelessBootstrap() {
        val wired=Rig(); wired.start(ProjectionTransport.CARPLAY_USB); wired.ready(); wired.advance(900)
        assertFalse(wired.effects.any { it is ProjectionEffect.SyncCarplayBluetooth })
        listOf(1,2,3,4).forEach { native ->
            val adopted=Rig(); adopted.start(); adopted.send(ProjectionEvent.ReceiverReady(adopted.id,native)); adopted.advance(900)
            assertFalse(adopted.effects.any { it is ProjectionEffect.SyncCarplayBluetooth })
        }
    }
    @Test fun phoneRequestOrDisconnectCancelsPendingBluetoothReplay() {
        val ready=Rig(); ready.start(); ready.ready(); ready.send(ProjectionEvent.WirelessRequest(ready.id)); ready.advance(900)
        assertFalse(ready.effects.any { it is ProjectionEffect.SyncCarplayBluetooth })
        val lost=Rig(); lost.start(); lost.ready(); lost.inputs=lost.inputs.copy(bluetoothLinked=false); lost.send(ProjectionEvent.Inputs(lost.inputs))
        lost.send(ProjectionEvent.Timeout(lost.id,ProjectionTimer.BLUETOOTH_SYNC)); lost.advance(900)
        assertFalse(lost.effects.any { it is ProjectionEffect.SyncCarplayBluetooth })
    }
    @Test fun phoneAdviceNeverCountsAsProgressOrDisconnectsAnExistingSession() {
        val r=Rig(); r.start(); r.ready(); r.wifi(); r.advance(800)
        val deadlines=r.timers.toMap(); val effects=r.effects.size
        r.send(ProjectionEvent.PhoneNotice(r.id,"Check iPhone Bluetooth settings"))
        assertEquals("Check iPhone Bluetooth settings",r.state.message)
        assertEquals(deadlines,r.timers); assertEquals(effects,r.effects.size)
        val publications=r.states.size
        r.send(ProjectionEvent.PhoneNotice(r.id,"Check iPhone Bluetooth settings"))
        assertEquals(publications,r.states.size)
        r.send(ProjectionEvent.Connected(r.id)); assertTrue(r.state.connected)
        r.send(ProjectionEvent.PhoneNotice(r.id,"Communication interrupted"))
        assertTrue(r.state.connected); assertTrue(r.timers.isEmpty())
        r.send(ProjectionEvent.PhoneNotice(r.id,null)); assertNull(r.state.phoneMessage)
        assertEquals("CarPlay connected",r.state.message)
    }
    @Test fun stalePhoneAdviceCannotCrossAttemptsOrAndroidAutoOwnership() {
        val r=Rig(); r.start(); r.ready(); val previous=r.id
        r.send(ProjectionEvent.PhoneNotice(r.id,"Check phone"))
        r.send(ProjectionEvent.Retry); r.stopped()
        assertNull(r.state.phoneMessage)
        r.send(ProjectionEvent.PhoneNotice(previous,"Stale phone")); assertNull(r.state.phoneMessage)
        r.ready(); r.send(ProjectionEvent.PhoneNotice(r.id,"Check phone"))
        r.send(ProjectionEvent.AutoVerified(r.id)); assertNull(r.state.phoneMessage)
        r.send(ProjectionEvent.PhoneNotice(r.id,"CarPlay only")); assertNull(r.state.phoneMessage)
    }
    @Test fun repeatedPhoneAdviceDoesNotPostponeNegotiationDeadline() {
        val r=Rig(); r.start(); r.ready(); r.wifi(); r.advance(800)
        repeat(5) { r.advance(10000); r.send(ProjectionEvent.PhoneNotice(r.id,"Check phone settings")) }
        r.advance(10000)
        assertEquals(ProjectionPhase.STOPPING,r.state.phase)
        assertEquals("Check phone settings",r.state.failure?.message)
    }
    @Test fun bluetoothSelectionClearsPhoneAdviceAfterCleanRelease() {
        val r=Rig(); r.start(); r.ready(); r.send(ProjectionEvent.PhoneNotice(r.id,"Check phone"))
        r.send(ProjectionEvent.Inputs(r.inputs.copy(selected=false))); r.stopped()
        assertEquals(ProjectionPhase.IDLE,r.state.phase); assertNull(r.state.phoneMessage)
    }
    @Test fun binderDeathRebindsAfterFactoryDelayOnceOwnershipIsClean() {
        val r=Rig(); r.start(); r.ready(); val dead=r.id
        r.send(ProjectionEvent.ReceiverDied(dead))
        assertEquals(ProjectionPhase.STOPPING,r.state.phase)
        r.stopped(); r.advance(799)
        assertEquals(ProjectionPhase.RETRYING,r.state.phase)
        r.advance(1)
        assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
        assertEquals(ProjectionEffect.PrepareReceiver(r.id),r.effects.filterIsInstance<ProjectionEffect.PrepareReceiver>().last())
        assertEquals(1,r.state.retry)
        r.send(ProjectionEvent.ReceiverDied(dead)); assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
    }
    @Test fun binderDeathRetainsStartCooldownAndKeepsReconnecting() {
        val r=Rig(); r.start(ProjectionTransport.CARPLAY_USB); r.ready(); r.send(ProjectionEvent.Connected(r.id))
        r.send(ProjectionEvent.ReceiverDied(r.id)); r.stopped(); r.advance(800); r.ready()
        assertEquals(ProjectionPhase.WAITING_FOR_PHONE,r.state.phase)
        assertEquals(1,r.effects.count { it is ProjectionEffect.StartCarplay })
        r.advance(9199); assertEquals(1,r.effects.count { it is ProjectionEffect.StartCarplay })
        r.advance(1); assertEquals(2,r.effects.count { it is ProjectionEffect.StartCarplay })
        r.send(ProjectionEvent.ReceiverDied(r.id)); r.stopped()
        assertEquals(ProjectionPhase.RETRYING,r.state.phase)
        val previous=r.id; r.advance(800); assertTrue(r.id>previous); assertEquals(2,r.state.retry)
        r.send(ProjectionEvent.Retry); r.stopped()
        assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase); assertEquals(0,r.state.retry)
    }
    @Test fun missingReceiverAttemptsRemainBoundedAndKeepRecovering() {
        val r=Rig(); r.start(); r.advance(59999)
        assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
        r.advance(1); assertEquals("CarPlay receiver did not become ready within 60 seconds",r.state.failure!!.message)
        r.stopped(); r.advance(1000); r.advance(60000); r.stopped()
        assertEquals(ProjectionPhase.RETRYING,r.state.phase)
        val failed=r.id; r.advance(1000); assertTrue(r.id>failed); assertEquals(2,r.state.retry)
        r.send(ProjectionEvent.Retry); r.stopped()
        assertEquals(0,r.state.retry)
        assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
    }
    @Test fun bluetoothCancellationWhileWaitingForReceiverRejectsLateReadinessAndDeath() {
        val r=Rig(); r.start(); val canceled=r.id
        r.send(ProjectionEvent.Inputs(r.inputs.copy(selected=false))); r.stopped()
        r.send(ProjectionEvent.ReceiverReady(canceled)); r.send(ProjectionEvent.ReceiverDied(canceled)); r.advance(120000)
        assertEquals(ProjectionPhase.IDLE,r.state.phase)
        assertEquals(1,r.effects.count { it is ProjectionEffect.PrepareReceiver })
    }
    @Test fun wiredCarplayStartsOnceAfterReceiverReadiness() {
        val r=Rig(); r.start(ProjectionTransport.CARPLAY_USB)
        assertFalse(r.effects.any { it is ProjectionEffect.StartCarplay }); r.ready()
        assertEquals(ProjectionEffect.StartCarplay(r.id,false),r.effects.last())
        r.ready(); assertEquals(1,r.effects.count { it is ProjectionEffect.StartCarplay })
        r.send(ProjectionEvent.Connected(r.id)); assertTrue(r.state.connected); assertTrue(r.timers.isEmpty())
        r.send(ProjectionEvent.Progress(r.id,"duplicate")); r.ready(); assertTrue(r.state.connected)
    }
    @Test fun wirelessCommandOrderAndReadinessReplacement() {
        val r=Rig(); r.start(); r.ready()
        assertFalse(r.effects.any { it is ProjectionEffect.OpenHotspot })
        r.send(ProjectionEvent.WirelessRequest(r.id)); r.send(ProjectionEvent.WirelessRequest(r.id))
        assertEquals(1,r.effects.count { it is ProjectionEffect.OpenHotspot })
        r.send(ProjectionEvent.HotspotReady(r.id))
        assertTrue(r.effects.last() is ProjectionEffect.ConfigureWifi)
        r.send(ProjectionEvent.WifiConfigured(r.id)); r.advance(799)
        assertFalse(r.effects.any { it is ProjectionEffect.StartCarplay })
        r.send(ProjectionEvent.HotspotReady(r.id)); r.send(ProjectionEvent.WifiConfigured(r.id)); r.advance(799)
        assertFalse(r.effects.any { it is ProjectionEffect.StartCarplay })
        r.advance(1); assertEquals(ProjectionEffect.StartCarplay(r.id,true),r.effects.last())
        r.send(ProjectionEvent.HotspotReady(r.id)); r.send(ProjectionEvent.WifiConfigured(r.id)); r.advance(1000)
        assertEquals(1,r.effects.count { it is ProjectionEffect.StartCarplay })
    }
    @Test fun androidAutoUsbUsesSessionCallback() {
        val r=Rig(); r.start(ProjectionTransport.AUTO_USB)
        assertTrue(r.effects.any { it is ProjectionEffect.PrepareUsb })
        r.send(ProjectionEvent.Progress(r.id,"accessory-switch")); r.send(ProjectionEvent.Progress(r.id,"accessory-enumerated"))
        assertFalse(r.state.connected); r.send(ProjectionEvent.Connected(r.id)); assertTrue(r.state.connected)
    }
    @Test fun verifiedAutoDiscoveryClaimsBeforeCredentialsAndCancelsCarplayTimer() {
        val r=Rig(); r.start(); r.ready(); r.wifi()
        r.send(ProjectionEvent.AutoVerified(r.id))
        assertEquals(ProjectionTransport.AUTO_WIFI,r.state.transport)
        r.send(ProjectionEvent.HotspotReady(r.id)); r.advance(1000)
        assertFalse(r.effects.any { it is ProjectionEffect.StartCarplay })
        assertEquals(ProjectionTransport.AUTO_WIFI,r.effects.filterIsInstance<ProjectionEffect.ConfigureWifi>().last().transport)
        r.send(ProjectionEvent.Progress(r.id,"tcp-accepted")); r.send(ProjectionEvent.Connected(r.id)); assertTrue(r.state.connected)
    }
    @Test fun verifiedAutoCanCancelCarplayNegotiationUntilConnected() {
        val r=Rig(); r.start(); r.ready(); r.wifi(); r.advance(800)
        r.send(ProjectionEvent.AutoVerified(r.id)); assertEquals(ProjectionTransport.AUTO_WIFI,r.state.transport)
        assertEquals(ProjectionTransport.AUTO_WIFI,r.effects.filterIsInstance<ProjectionEffect.ConfigureWifi>().last().transport)
        r.send(ProjectionEvent.Progress(r.id,"tcp-accepted")); r.send(ProjectionEvent.Connected(r.id))
        r.send(ProjectionEvent.AutoVerified(r.id)); assertTrue(r.state.connected)
    }
    @Test fun nativeCloseBeforeAnyApRequestDoesNotConsumeRetryBudget() {
        val r=Rig(); r.start(); r.ready(); r.send(ProjectionEvent.HotspotControl(r.id,false))
        assertEquals(ProjectionPhase.WAITING_FOR_PHONE,r.state.phase); assertEquals(0,r.state.retry)
    }
    @Test fun wiredOutranksDiscoveryButDoesNotInterruptConnectedWireless() {
        val r=Rig(); r.start(); r.ready(); r.wifi(); r.advance(800)
        r.send(ProjectionEvent.Connected(r.id)); r.send(ProjectionEvent.Inputs(r.inputs.copy(wired=ProjectionTransport.AUTO_USB)))
        assertEquals(ProjectionTransport.CARPLAY_WIFI,r.state.transport); assertTrue(r.state.connected)
        val other=Rig(); other.start(); other.ready(); other.wifi()
        other.send(ProjectionEvent.Inputs(other.inputs.copy(wired=ProjectionTransport.AUTO_USB))); assertEquals(ProjectionPhase.STOPPING,other.state.phase)
        other.stopped(); assertEquals(ProjectionTransport.AUTO_USB,other.state.transport)
    }
    @Test fun bluetoothSelectionCancelsWifiSwitchAndOldCallbacksCannotResurrectIt() {
        val r=Rig(); r.start(); r.ready(); r.send(ProjectionEvent.WirelessRequest(r.id)); val old=r.id
        r.send(ProjectionEvent.Inputs(r.inputs.copy(selected=false))); r.stopped()
        assertEquals(ProjectionPhase.IDLE,r.state.phase); assertTrue(r.effects.last() is ProjectionEffect.Restore)
        r.send(ProjectionEvent.HotspotReady(old)); r.send(ProjectionEvent.WifiConfigured(old)); r.send(ProjectionEvent.Connected(old)); r.advance(200000)
        assertEquals(ProjectionPhase.IDLE,r.state.phase)
    }
    @Test fun reconnectCallbacksDuringTeardownCannotRestartDiscovery() {
        val r=Rig(); r.start(); r.ready(); r.send(ProjectionEvent.Failed(r.id,"native failure"))
        val discoveries=r.effects.count { it is ProjectionEffect.DiscoverAuto }
        r.send(ProjectionEvent.Inputs(r.inputs.copy(bluetoothLinked=false)))
        r.send(ProjectionEvent.Inputs(r.inputs.copy(bluetoothLinked=true)))
        assertEquals(discoveries,r.effects.count { it is ProjectionEffect.DiscoverAuto })
        assertEquals(ProjectionPhase.STOPPING,r.state.phase)
    }
    @Test fun staleAttemptsAndOutOfOrderConnectionDoNotConnect() {
        val r=Rig(); r.start(); r.send(ProjectionEvent.Connected(r.id)); assertFalse(r.state.connected)
        val old=r.id; r.send(ProjectionEvent.Retry); r.stopped()
        assertTrue(r.id>old); r.send(ProjectionEvent.ReceiverReady(old)); r.send(ProjectionEvent.AutoVerified(old)); r.send(ProjectionEvent.Connected(old))
        assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
    }
    @Test fun hotspotDeadlineKeepsRetryingUntilBluetoothIsSelected() {
        val r=Rig(); r.start()
        repeat(5) {
            r.ready(); r.send(ProjectionEvent.WirelessRequest(r.id)); r.advance(15000)
            assertEquals(ProjectionPhase.STOPPING,r.state.phase)
            assertTrue(r.effects.filterIsInstance<ProjectionEffect.Teardown>().last().keepWifiDisabled)
            r.stopped(); assertEquals(ProjectionPhase.RETRYING,r.state.phase); r.advance(10000)
            assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
        }
        assertEquals(5,r.state.retry)
        r.send(ProjectionEvent.Inputs(r.inputs.copy(selected=false))); r.stopped(); r.advance(200000)
        assertEquals(ProjectionPhase.IDLE,r.state.phase); assertTrue(r.effects.last() is ProjectionEffect.Restore)
    }
    @Test fun liveSessionIsAdoptedWithoutStartingOrOpeningAnotherTransport() {
        val r=Rig(); r.start(); r.send(ProjectionEvent.ReceiverReady(r.id,4,ProjectionTransport.CARPLAY_WIFI))
        assertTrue(r.state.connected); assertTrue(r.timers.isEmpty())
        assertFalse(r.effects.any { it is ProjectionEffect.StartCarplay || it is ProjectionEffect.OpenHotspot })
        r.send(ProjectionEvent.ReceiverReady(r.id,4)); assertTrue(r.state.connected)
    }
    @Test fun explicitBluetoothPreferenceReleasesAnUnexpectedLiveNativeSession() {
        val r=Rig(); r.send(ProjectionEvent.Inputs(ProjectionInputs(selected=false)))
        r.send(ProjectionEvent.UnselectedNativeSession(ProjectionTransport.CARPLAY_WIFI))
        assertEquals(ProjectionPhase.STOPPING,r.state.phase)
        assertTrue(r.effects.last() is ProjectionEffect.Teardown)
        r.stopped(); assertEquals(ProjectionPhase.IDLE,r.state.phase)
        assertFalse(r.effects.any { it is ProjectionEffect.StartCarplay })
    }
    @Test fun existingNegotiationIsAdoptedWithoutDuplicateWiredStart() {
        val r=Rig(); r.start(ProjectionTransport.CARPLAY_USB); r.send(ProjectionEvent.ReceiverReady(r.id,3))
        assertEquals(ProjectionPhase.NEGOTIATING,r.state.phase)
        assertFalse(r.effects.any { it is ProjectionEffect.StartCarplay })
        r.send(ProjectionEvent.Connected(r.id)); assertTrue(r.state.connected)
    }
    @Test fun onlyNewMilestonesResetProgressAndCapRemainsFixed() {
        val r=Rig(); r.start(ProjectionTransport.AUTO_USB)
        r.advance(50000); r.send(ProjectionEvent.Progress(r.id,"accessory")); r.advance(50000)
        r.send(ProjectionEvent.Progress(r.id,"accessory")); r.advance(10000)
        assertEquals(ProjectionPhase.STOPPING,r.state.phase)
        val cap=Rig(); cap.start(ProjectionTransport.AUTO_USB)
        cap.advance(50000); cap.send(ProjectionEvent.Progress(cap.id,"one")); cap.advance(50000); cap.send(ProjectionEvent.Progress(cap.id,"two")); cap.advance(20000)
        assertEquals(ProjectionPhase.STOPPING,cap.state.phase); assertTrue(cap.state.failure!!.message.contains("120"))
    }
    @Test fun teardownTimeoutAbandonsRetry() {
        val r=Rig(); r.start(); r.send(ProjectionEvent.Failed(r.id,"Binder death")); r.advance(10000)
        assertEquals(ProjectionPhase.FAILED,r.state.phase); assertEquals(ProjectionPhase.STOPPING,r.state.failure!!.phase)
        r.stopped(); r.advance(120000); assertEquals(ProjectionPhase.FAILED,r.state.phase)
    }
    @Test fun unrecoverableSetupFailureDoesNotRetry() {
        val r=Rig(); r.start(); r.send(ProjectionEvent.Failed(r.id,"Provision privileges",false)); r.stopped()
        assertEquals(ProjectionPhase.FAILED,r.state.phase); assertFalse(r.state.failure!!.recoverable); assertEquals(0,r.state.retry)
    }
    @Test fun callsDuringNegotiationCancelAndResumeWithoutTakingActiveCallAudio() {
        val r=Rig(); r.start(); r.ready(); r.wifi(); r.advance(800)
        r.inputs=r.inputs.copy(calling=true); r.send(ProjectionEvent.Inputs(r.inputs)); r.stopped()
        assertEquals(ProjectionPhase.IDLE,r.state.phase); r.send(ProjectionEvent.Retry); assertEquals(ProjectionPhase.IDLE,r.state.phase)
        r.inputs=r.inputs.copy(calling=false); r.send(ProjectionEvent.Inputs(r.inputs)); assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
    }
    @Test fun carplayCooldownSurvivesRetryAndExplicitModeSwitch() {
        val r=Rig(); r.start(ProjectionTransport.CARPLAY_USB); r.ready(); r.send(ProjectionEvent.Failed(r.id,"AP loss")); r.stopped(); r.advance(9999)
        assertEquals(ProjectionPhase.RETRYING,r.state.phase); r.advance(1); r.ready()
        assertEquals(2,r.effects.count { it is ProjectionEffect.StartCarplay })
    }
    @Test fun genuineNewPhoneResetsBudgetButRepeatedCallbacksDoNot() {
        val r=Rig(); r.start(); r.send(ProjectionEvent.Failed(r.id,"permission denied",false)); r.stopped(); val previous=r.id
        r.send(ProjectionEvent.Inputs(r.inputs)); assertEquals(previous,r.id)
        r.send(ProjectionEvent.Inputs(r.inputs.copy(phoneKey="phone-b"))); assertTrue(r.id>previous); assertEquals(0,r.state.retry)
    }
    @Test fun explicitDisconnectSuppressesReconnectUntilRetryOrNewPhone() {
        val r=Rig(); r.start(); r.send(ProjectionEvent.Stop); r.stopped(); r.send(ProjectionEvent.Inputs(r.inputs))
        assertEquals(ProjectionPhase.IDLE,r.state.phase); r.send(ProjectionEvent.Retry); assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
    }
    @Test fun serviceRecreationSharesCooldownAndCannotReuseDirtyOwnership() {
        val timing=ProjectionTiming(); val old=Rig(timing); old.start(ProjectionTransport.CARPLAY_USB); old.ready()
        old.send(ProjectionEvent.Stop); old.stopped()
        val next=Rig(timing); next.start(ProjectionTransport.CARPLAY_USB); next.ready()
        assertFalse(next.effects.any { it is ProjectionEffect.StartCarplay }); next.advance(10000)
        assertEquals(1,next.effects.count { it is ProjectionEffect.StartCarplay })
        next.send(ProjectionEvent.Failed(next.id,"stop failed")); next.advance(10000)
        next.send(ProjectionEvent.Retry); assertEquals(ProjectionPhase.STOPPING,next.state.phase)
        next.stopped(); assertEquals(ProjectionPhase.PREPARING_RECEIVER,next.state.phase)
    }
    @Test fun nativeHotspotCloseAndTransportLossRecover() {
        val r=Rig(); r.start(); r.ready(); r.wifi(); r.advance(800); r.send(ProjectionEvent.Connected(r.id))
        r.send(ProjectionEvent.HotspotControl(r.id,false)); assertEquals(ProjectionPhase.STOPPING,r.state.phase)
        r.stopped(); r.advance(10000); assertEquals(1,r.state.retry)
    }
    @Test fun autoDecoderFaultRetiresConnectedSessionThenRetriesWithFreshAttempt() {
        val r=Rig(); r.start(ProjectionTransport.AUTO_USB)
        r.send(ProjectionEvent.Progress(r.id,"auto-transport-started"))
        val id=r.id
        val readiness=AutoVideoReadiness({ r.send(ProjectionEvent.Connected(id)) },{ r.send(ProjectionEvent.Progress(id,it)) })
        readiness.surface(true); readiness.negotiated(); readiness.frame()
        assertFalse(r.state.connected)
        readiness.rendered(); assertTrue(r.state.connected)
        val decoder=AutoVideoPipeline({ _,_,_,_ -> error("Configure failed") },{ r.send(ProjectionEvent.Failed(id,it)) },{})
        decoder.surface(Any()); assertEquals(ProjectionPhase.STOPPING,r.state.phase)
        assertEquals(1,r.effects.filterIsInstance<ProjectionEffect.Teardown>().size)
        r.stopped(); r.advance(1000); assertTrue(r.id>id)
        r.send(ProjectionEvent.Failed(id,"stale decoder callback"))
        assertEquals(ProjectionPhase.PREPARING_RECEIVER,r.state.phase)
    }
    @Test fun autoDecoderFailureRequiresConfirmedTeardownBeforeRetry() {
        val r=Rig(); r.start(ProjectionTransport.AUTO_USB)
        r.send(ProjectionEvent.Progress(r.id,"auto-video-negotiated")); r.send(ProjectionEvent.Connected(r.id))
        r.send(ProjectionEvent.Failed(r.id,"video output failed")); r.stopped(false); r.advance(120000)
        assertEquals(ProjectionPhase.FAILED,r.state.phase)
        assertEquals(ProjectionPhase.STOPPING,r.state.failure!!.phase)
        assertEquals(0,r.state.retry)
    }
}
