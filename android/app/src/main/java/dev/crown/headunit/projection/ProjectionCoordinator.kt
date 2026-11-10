package dev.crown.headunit.projection

/** Pure state machine. The service calls accept exclusively on its serialized executor. */
enum class ProjectionTransport { NONE, CARPLAY_USB, CARPLAY_WIFI, AUTO_USB, AUTO_WIFI;
    val wireless get()=this==CARPLAY_WIFI || this==AUTO_WIFI
    val auto get()=this==AUTO_USB || this==AUTO_WIFI
}
enum class ProjectionPhase { IDLE, PREPARING_RECEIVER, WAITING_FOR_PHONE, PREPARING_WIFI, NEGOTIATING, CONNECTED, STOPPING, RETRYING, FAILED }
data class ProjectionFailure(val phase:ProjectionPhase,val message:String,val recoverable:Boolean=true,val retryAllowed:Boolean=true)
data class ProjectionState(val attempt:Long=0,val transport:ProjectionTransport=ProjectionTransport.NONE,
    val phase:ProjectionPhase=ProjectionPhase.IDLE,val failure:ProjectionFailure?=null,val retry:Int=0,
    val phoneMessage:String?=null) {
    val connected get()=phase==ProjectionPhase.CONNECTED
    val message get()=failure?.takeIf { phase==ProjectionPhase.FAILED }?.let { "${it.phase.name.lowercase().replace('_',' ')}: ${it.message}" }
        ?: phoneMessage?.takeIf { phase in setOf(ProjectionPhase.WAITING_FOR_PHONE,ProjectionPhase.PREPARING_WIFI,ProjectionPhase.NEGOTIATING,ProjectionPhase.CONNECTED) }
        ?: when(phase) {
        ProjectionPhase.IDLE -> "Connect your phone to begin"
        ProjectionPhase.PREPARING_RECEIVER -> "Preparing phone receiver"
        ProjectionPhase.WAITING_FOR_PHONE -> "Waiting for your phone"
        ProjectionPhase.PREPARING_WIFI -> "Preparing projection Wi-Fi"
        ProjectionPhase.NEGOTIATING -> "Connecting to your phone"
        ProjectionPhase.CONNECTED -> if(transport.auto) "Android Auto connected" else "CarPlay connected"
        ProjectionPhase.STOPPING -> "Disconnecting phone"
        ProjectionPhase.RETRYING -> "Retrying phone connection"
        ProjectionPhase.FAILED -> "Phone connection failed"
    }
}
data class ProjectionInputs(val selected:Boolean=false,val calling:Boolean=false,val bluetoothLinked:Boolean=false,
    val phoneKey:String?=null,val wired:ProjectionTransport=ProjectionTransport.NONE)
enum class ProjectionTimer { PROGRESS, CAP, HOTSPOT, HOTSPOT_OPEN, START, RETRY, TEARDOWN, BLUETOOTH_SYNC, RECOVERY }
sealed interface ProjectionEvent {
    data class Inputs(val value:ProjectionInputs):ProjectionEvent
    data class SetupFailure(val message:String):ProjectionEvent
    data object Retry:ProjectionEvent
    data object Stop:ProjectionEvent
    data class ReceiverReady(val attempt:Long,val existingState:Int=0,val existingTransport:ProjectionTransport?=null):ProjectionEvent
    data class WirelessRequest(val attempt:Long):ProjectionEvent
    data class BluetoothInputsChanged(val attempt:Long):ProjectionEvent
    data class AutoVerified(val attempt:Long):ProjectionEvent
    data class HotspotControl(val attempt:Long,val open:Boolean):ProjectionEvent
    data class HotspotReady(val attempt:Long):ProjectionEvent
    data class WifiConfigured(val attempt:Long):ProjectionEvent
    data class Progress(val attempt:Long,val milestone:String):ProjectionEvent
    data class PhoneNotice(val attempt:Long,val message:String?):ProjectionEvent
    data class AutoPhoneNotice(val attempt:Long,val message:String?):ProjectionEvent
    data class Connected(val attempt:Long):ProjectionEvent
    data class AutoHandover(val attempt:Long):ProjectionEvent
    data class ReceiverDied(val attempt:Long):ProjectionEvent
    data class UnselectedNativeSession(val transport:ProjectionTransport):ProjectionEvent
    data class Failed(val attempt:Long,val message:String,val recoverable:Boolean=true):ProjectionEvent
    data class Stopped(val attempt:Long,val clean:Boolean):ProjectionEvent
    data class Timeout(val attempt:Long,val timer:ProjectionTimer):ProjectionEvent
}
sealed interface ProjectionEffect {
    data class PrepareReceiver(val attempt:Long):ProjectionEffect
    data class DiscoverAuto(val attempt:Long):ProjectionEffect
    data class PrepareUsb(val attempt:Long):ProjectionEffect
    data class OpenHotspot(val attempt:Long):ProjectionEffect
    data class ConfigureWifi(val attempt:Long,val transport:ProjectionTransport):ProjectionEffect
    data class StartCarplay(val attempt:Long,val wireless:Boolean):ProjectionEffect
    data class SyncCarplayBluetooth(val attempt:Long):ProjectionEffect
    data class Teardown(val attempt:Long,val keepWifiDisabled:Boolean):ProjectionEffect
    data object Restore:ProjectionEffect
    data class Schedule(val attempt:Long,val timer:ProjectionTimer,val delayMs:Long):ProjectionEffect
    data class Cancel(val timer:ProjectionTimer):ProjectionEffect
    data object CancelAll:ProjectionEffect
}
class ProjectionTiming { var lastCarplayStart:Long?=null; var lastHotspotOpen:Long?=null }
class ProjectionCoordinator(private val now:()->Long,private val effect:(ProjectionEffect)->Unit,
    private val publish:(ProjectionState)->Unit,private val timing:ProjectionTiming=ProjectionTiming()) {
    var state=ProjectionState(); private set
    private var inputs=ProjectionInputs()
    private var enabled=true
    private var receiverReady=false
    private var wifiRequested=false
    private var wirelessRequested=false
    private var started=false
    private var hotspotReady=false
    private var pending:ProjectionTransport?=null
    private var retryPending=false
    private var retryDelayMs=1000L
    private var ownershipClean=true
    private var recoveryDeadline:Long?=null
    private var recoveryPaused=false
    private var lastPhoneKey:String?=null
    private fun scheduleRecovery() { recoveryDeadline?.let { timer(ProjectionTimer.RECOVERY,it-now()) } }
    private fun clearRecovery() {
        recoveryDeadline=null
        effect(ProjectionEffect.Cancel(ProjectionTimer.RECOVERY))
    }
    private fun expireRecovery() {
        clearRecovery(); recoveryPaused=true; retryPending=false; pending=null
        state=state.copy(failure=null,phoneMessage=null)
        if(state.phase in setOf(ProjectionPhase.IDLE,ProjectionPhase.RETRYING,ProjectionPhase.FAILED)) {
            effect(ProjectionEffect.CancelAll)
            state=state.copy(transport=ProjectionTransport.NONE); phase(ProjectionPhase.IDLE)
            effect(ProjectionEffect.Restore)
        } else stop()
    }
    private val milestones=mutableSetOf<String>()
    private fun phase(value:ProjectionPhase) { if(state.phase!=value) {
        state=state.copy(phase=value,phoneMessage=if(value==ProjectionPhase.IDLE) null else state.phoneMessage); publish(state)
    } }
    private fun timer(value:ProjectionTimer,delay:Long)=effect(ProjectionEffect.Schedule(state.attempt,value,delay.coerceAtLeast(0)))
    private fun progress(key:String) {
        if(milestones.add(key) && state.phase !in setOf(ProjectionPhase.IDLE,ProjectionPhase.STOPPING,ProjectionPhase.FAILED,ProjectionPhase.CONNECTED)) timer(ProjectionTimer.PROGRESS,60000)
    }
    private fun begin(transport:ProjectionTransport,retry:Int=0) {
        if(!ownershipClean) { stop(next=transport); return }
        effect(ProjectionEffect.CancelAll)
        if(transport!=ProjectionTransport.CARPLAY_WIFI)clearRecovery()
        receiverReady=false; hotspotReady=false; wifiRequested=false; wirelessRequested=false; started=false; milestones.clear()
        state=ProjectionState(state.attempt+1,transport,ProjectionPhase.PREPARING_RECEIVER,retry=retry); publish(state)
        timer(ProjectionTimer.PROGRESS,60000); timer(ProjectionTimer.CAP,120000)
        scheduleRecovery()
        if(transport==ProjectionTransport.AUTO_USB) effect(ProjectionEffect.PrepareUsb(state.attempt))
        else {
            effect(ProjectionEffect.PrepareReceiver(state.attempt))
            if(transport.wireless && inputs.bluetoothLinked)effect(ProjectionEffect.DiscoverAuto(state.attempt))
        }
    }
    private fun openWifi() {
        if(wifiRequested || !receiverReady || inputs.calling)return
        effect(ProjectionEffect.Cancel(ProjectionTimer.BLUETOOTH_SYNC))
        if(state.transport==ProjectionTransport.CARPLAY_WIFI) {
            val cooldown=timing.lastHotspotOpen?.let { 10000-(now()-it) } ?: 0
            if(cooldown>0) { timer(ProjectionTimer.HOTSPOT_OPEN,cooldown); return }
            timing.lastHotspotOpen=now()
        }
        wifiRequested=true; phase(ProjectionPhase.PREPARING_WIFI); progress("wifi-preparation")
        timer(ProjectionTimer.HOTSPOT,15000); effect(ProjectionEffect.OpenHotspot(state.attempt))
    }
    private fun stop(retry:Boolean=false,next:ProjectionTransport?=null) {
        if(state.phase==ProjectionPhase.STOPPING) { if(!retry)retryPending=false; pending=next; return }
        effect(ProjectionEffect.CancelAll); retryPending=retry; pending=next
        phase(ProjectionPhase.STOPPING); timer(ProjectionTimer.TEARDOWN,10000)
        scheduleRecovery()
        effect(ProjectionEffect.Teardown(state.attempt,retry || next?.wireless==true))
    }
    private fun fail(message:String,recoverable:Boolean=true,retryDelay:Long=1000) {
        if(state.phase in setOf(ProjectionPhase.IDLE,ProjectionPhase.FAILED,ProjectionPhase.STOPPING))return
        if(!recoverable)clearRecovery()
        else if(state.connected && state.transport==ProjectionTransport.CARPLAY_WIFI && recoveryDeadline==null)
            recoveryDeadline=now()+30000
        state=state.copy(failure=ProjectionFailure(state.phase,message,recoverable)); publish(state)
        retryDelayMs=retryDelay
        stop(recoverable && enabled && inputs.selected && !inputs.calling)
    }
    private fun startCarplay() {
        if(started || inputs.calling || !inputs.selected || !receiverReady)return
        val remaining=timing.lastCarplayStart?.let { 10000-(now()-it) } ?: 0
        if(remaining>0) { timer(ProjectionTimer.START,remaining); return }
        started=true; timing.lastCarplayStart=now(); phase(ProjectionPhase.NEGOTIATING); progress("native-start")
        effect(ProjectionEffect.StartCarplay(state.attempt,state.transport.wireless))
    }
    private fun current(attempt:Long)=attempt==state.attempt && state.phase !in setOf(ProjectionPhase.IDLE,ProjectionPhase.FAILED,ProjectionPhase.STOPPING,ProjectionPhase.RETRYING)
    fun accept(event:ProjectionEvent) {
        if(recoveryDeadline?.let { now()>=it }==true)expireRecovery()
        when(event) {
            is ProjectionEvent.SetupFailure -> {
                clearRecovery()
                effect(ProjectionEffect.CancelAll)
                state=state.copy(phase=ProjectionPhase.FAILED,failure=ProjectionFailure(ProjectionPhase.PREPARING_WIFI,event.message,false,false)); publish(state)
            }
            is ProjectionEvent.Inputs -> {
                val old=inputs; inputs=event.value
                if(old.bluetoothLinked && !inputs.bluetoothLinked)effect(ProjectionEffect.Cancel(ProjectionTimer.BLUETOOTH_SYNC))
                val newPhone=inputs.phoneKey!=null && inputs.phoneKey!=lastPhoneKey
                if(inputs.phoneKey!=null)lastPhoneKey=inputs.phoneKey
                val resume=recoveryPaused && (newPhone || (!old.bluetoothLinked && inputs.bluetoothLinked) ||
                    (inputs.wired!=ProjectionTransport.NONE && inputs.wired!=old.wired) || (!old.selected && inputs.selected))
                if(newPhone)enabled=true
                if(resume) {
                    recoveryPaused=false; clearRecovery()
                    if(enabled && inputs.selected && !inputs.calling && state.phase==ProjectionPhase.STOPPING)
                        pending=inputs.wired.takeUnless { it==ProjectionTransport.NONE } ?: ProjectionTransport.CARPLAY_WIFI
                }
                if(recoveryPaused)return
                if(!inputs.selected || !enabled) {
                    if(state.phase==ProjectionPhase.FAILED) {
                        state=state.copy(transport=ProjectionTransport.NONE,failure=null); phase(ProjectionPhase.IDLE); effect(ProjectionEffect.Restore)
                    } else if(state.phase!=ProjectionPhase.IDLE)stop()
                    return
                }
                if(inputs.calling && !state.connected) { if(state.phase !in setOf(ProjectionPhase.IDLE,ProjectionPhase.STOPPING,ProjectionPhase.FAILED))stop(); return }
                if((!inputs.calling && state.phase==ProjectionPhase.IDLE) || (newPhone && state.phase==ProjectionPhase.FAILED && !inputs.calling)) {
                    begin(inputs.wired.takeUnless { it==ProjectionTransport.NONE } ?: ProjectionTransport.CARPLAY_WIFI,if(newPhone)0 else state.retry); return
                }
                // USB outranks discovery, but never interrupts an established wireless session.
                if(inputs.wired!=ProjectionTransport.NONE && inputs.wired!=state.transport && !state.connected && state.phase!=ProjectionPhase.FAILED) {
                    stop(next=inputs.wired); return
                }
                if(old.wired!=ProjectionTransport.NONE && inputs.wired==ProjectionTransport.NONE && !state.transport.wireless && state.phase!=ProjectionPhase.STOPPING) {
                    stop(); return
                }
                if(current(state.attempt) && !state.connected && receiverReady && state.transport.wireless && inputs.bluetoothLinked && !old.bluetoothLinked) {
                    effect(ProjectionEffect.DiscoverAuto(state.attempt))
                    if(state.transport==ProjectionTransport.CARPLAY_WIFI && state.phase==ProjectionPhase.WAITING_FOR_PHONE)timer(ProjectionTimer.BLUETOOTH_SYNC,600)
                }
            }
            ProjectionEvent.Retry -> {
                enabled=true
                recoveryPaused=false; clearRecovery()
                if(!inputs.selected || inputs.calling)return
                val transport=inputs.wired.takeUnless { it==ProjectionTransport.NONE } ?: ProjectionTransport.CARPLAY_WIFI
                if(state.phase in setOf(ProjectionPhase.IDLE,ProjectionPhase.FAILED)) { if(ownershipClean)begin(transport) else stop(next=transport) }
                else if(!state.connected)stop(next=transport)
            }
            ProjectionEvent.Stop -> {
                enabled=false
                recoveryPaused=false; clearRecovery()
                if(state.phase !in setOf(ProjectionPhase.IDLE,ProjectionPhase.FAILED))stop()
                else { state=state.copy(transport=ProjectionTransport.NONE,failure=null); phase(ProjectionPhase.IDLE); effect(ProjectionEffect.Restore) }
            }
            is ProjectionEvent.UnselectedNativeSession -> if(state.phase==ProjectionPhase.IDLE && !inputs.selected) {
                state=ProjectionState(state.attempt+1,event.transport,ProjectionPhase.PREPARING_RECEIVER); publish(state)
                stop()
            }
            is ProjectionEvent.ReceiverReady -> if(current(event.attempt) && !receiverReady && !state.connected) {
                if(event.existingState==4) {
                    receiverReady=true; started=true
                    state=state.copy(transport=event.existingTransport ?: state.transport); publish(state)
                    clearRecovery()
                    effect(ProjectionEffect.CancelAll); phase(ProjectionPhase.CONNECTED)
                    return
                }
                if(event.existingState in 1..3) {
                    receiverReady=true; started=true
                    state=state.copy(transport=event.existingTransport ?: state.transport); publish(state)
                    phase(ProjectionPhase.NEGOTIATING); progress("adopted-native-negotiation")
                    return
                }
                receiverReady=true; phase(ProjectionPhase.WAITING_FOR_PHONE); progress("receiver-ready")
                if(state.transport==ProjectionTransport.CARPLAY_USB)startCarplay()
                else if(wirelessRequested || state.transport==ProjectionTransport.AUTO_WIFI)openWifi()
                else if(state.transport==ProjectionTransport.CARPLAY_WIFI && inputs.bluetoothLinked)timer(ProjectionTimer.BLUETOOTH_SYNC,900)
            }
            is ProjectionEvent.BluetoothInputsChanged -> if(current(event.attempt) && receiverReady && inputs.bluetoothLinked && !inputs.calling &&
                state.transport==ProjectionTransport.CARPLAY_WIFI && state.phase==ProjectionPhase.WAITING_FOR_PHONE)timer(ProjectionTimer.BLUETOOTH_SYNC,600)
            is ProjectionEvent.WirelessRequest -> if(current(event.attempt) && state.transport==ProjectionTransport.CARPLAY_WIFI && inputs.selected && !inputs.calling && !started) {
                wirelessRequested=true; openWifi()
            }
            is ProjectionEvent.AutoVerified -> if(current(event.attempt) && state.transport.wireless && !state.connected && inputs.selected && !inputs.calling && inputs.wired==ProjectionTransport.NONE) {
                clearRecovery()
                effect(ProjectionEffect.Cancel(ProjectionTimer.BLUETOOTH_SYNC))
                effect(ProjectionEffect.Cancel(ProjectionTimer.START)); started=false; state=state.copy(transport=ProjectionTransport.AUTO_WIFI,phoneMessage=null); publish(state)
                progress("auto-verified"); effect(ProjectionEffect.Cancel(ProjectionTimer.HOTSPOT_OPEN))
                if(hotspotReady)effect(ProjectionEffect.ConfigureWifi(state.attempt,state.transport)) else openWifi()
            }
            is ProjectionEvent.HotspotControl -> if(current(event.attempt) && state.transport.wireless) {
                if(event.open) { if(state.transport==ProjectionTransport.CARPLAY_WIFI)wirelessRequested=true; openWifi() }
                else if(wifiRequested || state.connected || started)fail("Projection hotspot closed")
            }
            is ProjectionEvent.HotspotReady -> if(current(event.attempt) && wifiRequested && state.transport.wireless && !started) {
                hotspotReady=true; effect(ProjectionEffect.Cancel(ProjectionTimer.HOTSPOT)); phase(ProjectionPhase.NEGOTIATING); progress("hotspot-ready")
                effect(ProjectionEffect.ConfigureWifi(state.attempt,state.transport))
            }
            is ProjectionEvent.WifiConfigured -> if(current(event.attempt) && state.transport==ProjectionTransport.CARPLAY_WIFI && !started)timer(ProjectionTimer.START,800)
            is ProjectionEvent.Progress -> if(current(event.attempt) && !state.connected) {
                if(state.transport==ProjectionTransport.AUTO_USB || (receiverReady && state.phase!=ProjectionPhase.PREPARING_WIFI))phase(ProjectionPhase.NEGOTIATING)
                progress(event.milestone)
            }
            is ProjectionEvent.PhoneNotice -> if(current(event.attempt) && !state.transport.auto && state.phoneMessage!=event.message) {
                state=state.copy(phoneMessage=event.message); publish(state)
            }
            is ProjectionEvent.AutoPhoneNotice -> if(current(event.attempt) && state.transport.auto && state.phoneMessage!=event.message) {
                state=state.copy(phoneMessage=event.message); publish(state)
            }
            is ProjectionEvent.AutoHandover -> if(current(event.attempt) && state.connected && state.transport==ProjectionTransport.AUTO_WIFI && inputs.selected && !inputs.calling) {
                effect(ProjectionEffect.CancelAll);milestones.clear()
                state=state.copy(phase=ProjectionPhase.NEGOTIATING,failure=null,retry=0,phoneMessage="Connecting to selected phone");publish(state)
                timer(ProjectionTimer.PROGRESS,60000);timer(ProjectionTimer.CAP,120000)
            }
            is ProjectionEvent.Connected -> if(current(event.attempt) && state.phase==ProjectionPhase.NEGOTIATING) {
                clearRecovery()
                effect(ProjectionEffect.CancelAll); phase(ProjectionPhase.CONNECTED)
            }
            is ProjectionEvent.Failed -> if(current(event.attempt))fail(event.message,event.recoverable)
            is ProjectionEvent.ReceiverDied -> if(current(event.attempt))fail("CarPlay receiver Binder died",retryDelay=800)
            is ProjectionEvent.Stopped -> if(event.attempt==state.attempt && state.phase==ProjectionPhase.STOPPING) {
                effect(ProjectionEffect.Cancel(ProjectionTimer.TEARDOWN))
                ownershipClean=event.clean
                if(!event.clean) {
                    clearRecovery()
                    pending=null; retryPending=false; state=state.copy(failure=ProjectionFailure(ProjectionPhase.STOPPING,"Receiver ownership could not be released")); phase(ProjectionPhase.FAILED); effect(ProjectionEffect.Restore)
                } else if(pending!=null && enabled && inputs.selected && !inputs.calling) { val next=pending!!; pending=null; begin(next) }
                else if(retryPending && enabled && inputs.selected && !inputs.calling) {
                    retryPending=false; phase(ProjectionPhase.RETRYING)
                    // Receiver lookup is not a phone start: recover Binder at 800 ms, then
                    // startCarplay still enforces the OEM ten-second session-start cooldown.
                    timer(ProjectionTimer.RETRY,if(state.transport.auto || retryDelayMs==800L)retryDelayMs else timing.lastCarplayStart?.let { (10000-(now()-it)).coerceAtLeast(retryDelayMs) } ?: retryDelayMs)
                } else {
                    val failed=state.failure!=null && enabled && inputs.selected
                    if(!failed)state=state.copy(failure=null,transport=ProjectionTransport.NONE)
                    phase(if(failed)ProjectionPhase.FAILED else ProjectionPhase.IDLE); effect(ProjectionEffect.Restore)
                }
            }
            is ProjectionEvent.Timeout -> if(event.attempt==state.attempt)when(event.timer) {
                ProjectionTimer.RECOVERY -> Unit // The absolute deadline is checked before every event.
                ProjectionTimer.BLUETOOTH_SYNC -> if(current(event.attempt) && receiverReady && inputs.selected && inputs.bluetoothLinked && !inputs.calling &&
                    state.transport==ProjectionTransport.CARPLAY_WIFI && state.phase==ProjectionPhase.WAITING_FOR_PHONE)
                    effect(ProjectionEffect.SyncCarplayBluetooth(state.attempt))
                ProjectionTimer.HOTSPOT_OPEN -> if(current(event.attempt))openWifi()
                ProjectionTimer.START -> if(current(event.attempt))startCarplay()
                ProjectionTimer.RETRY -> if(state.phase==ProjectionPhase.RETRYING)begin(inputs.wired.takeUnless { it==ProjectionTransport.NONE } ?: ProjectionTransport.CARPLAY_WIFI,state.retry+1)
                ProjectionTimer.TEARDOWN -> if(state.phase==ProjectionPhase.STOPPING)accept(ProjectionEvent.Stopped(event.attempt,false))
                ProjectionTimer.PROGRESS -> if(current(event.attempt))fail(state.phoneMessage ?: if(state.phase==ProjectionPhase.PREPARING_RECEIVER && state.transport!=ProjectionTransport.AUTO_USB)
                    "CarPlay receiver did not become ready within 60 seconds" else "No phone negotiation progress for 60 seconds")
                ProjectionTimer.CAP -> if(current(event.attempt))fail(state.phoneMessage ?: "Phone negotiation exceeded 120 seconds")
                ProjectionTimer.HOTSPOT -> if(current(event.attempt))fail("Projection Wi-Fi was not ready within 15 seconds")
            }
        }
    }
}
