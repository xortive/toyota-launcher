package dev.crown.headunit.projection

import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.*
import android.util.Log
import android.view.Surface
import android.view.MotionEvent
import dev.crown.headunit.MainActivity
import dev.crown.headunit.R
import dev.crown.headunit.media.MediaRepository
import dev.crown.headunit.media.PhoneMode
import dev.crown.headunit.media.AudioSource
import dev.crown.headunit.headunit.HeadunitRepository
import java.util.concurrent.*

/** One serialized connection owner. Binder and transport work report generation-tagged events. */
class ProjectionService:Service() {
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadScheduledExecutor()
    private val nativeIo=receiverExecutor
    private val released=CompletableFuture<Boolean>()
    private var nativeStopCompletion:((Boolean)->Unit)?=null
    private var nativeStopObserved=false
    private var nativeAutoCompletion:(()->Unit)?=null
    private var nativeAutoStopped=false
    private var bindingTask:ScheduledFuture<*>?=null
    private lateinit var receiverLife:ReceiverLiveness
    private var receiverWaitingAttempt:Long?=null
    private var receiverIssue:String?=null
    @Volatile private var screenVisible=true
    private var ignitionOn=true
    private var resumeAfterWake=false
    private var wirelessRequestPhone:String?=null
    private var nativeCalling=false
    private var unselectedSessionPending=false
    private lateinit var controls:FytProjectionControls
    private lateinit var bluetoothTransport:CarplayBluetoothTransport
    private var firstStart=true
    private var initializing=true
    private var setupIssue:String?=null
    private val timers=mutableMapOf<ProjectionTimer,ScheduledFuture<*>>()
    private lateinit var coordinator:ProjectionCoordinator
    @Volatile private var client:NativeProjectionClient?=null
    @Volatile private var video:ProjectionVideoReceiver?=null
    private var listener:ProjectionListener?=null
    private lateinit var audio:FytProjectionAudio
    private lateinit var firmware:FytProjectionFirmwareStatus
    private lateinit var manager:AudioManager
    private var mediaFocus:AudioFocusRequest?=null
    private var auxiliaryFocus:AudioFocusRequest?=null
    private var voiceFocus:AudioFocusRequest?=null
    private var navigationFocus:AudioFocusRequest?=null
    private var observedFocusPlan:ProjectionFocusPlan?=null
    @Volatile private var configured=false
    private var configuredDriverSide:Int?=null
    private var configuredFrameRate:Int?=null
    private var homeLaunchScheduled=false
    private lateinit var wireless:WirelessHotspot
    private lateinit var androidAuto:AndroidAutoUsbReceiver
    private lateinit var autoWireless:AndroidAutoWirelessReceiver
    private lateinit var autoHandover:AutoPhoneHandover
    private var handoverDeadline:java.util.concurrent.ScheduledFuture<*>?=null
    private var autoWifiConfig:android.net.wifi.WifiConfiguration?=null
    private var autoNetwork:AutoWifiNetwork?=null
    private var bluetoothIdentity:Pair<String,String>?=null
    private var sentIdentity:Pair<String,String>?=null
    private var observedBootstrapPhone:String?=null
    private var observedBootstrapLink=false
    private var illumination:Int?=null
    private var observedAudioSettings:List<Int?>?=null
    private var observedDriverSide:Int?=null
    @Volatile private var startupNativeState=0
    @Volatile private var output:Surface?=null
    @Volatile private var alive=true
    @Volatile var snapshot=ProjectionState(); private set
    val androidAutoActive get()=snapshot.transport.auto
    val phoneName get()=if(androidAutoActive) "Android Auto" else "CarPlay"
    val nativeState get()=if(snapshot.connected)4 else if(snapshot.phase==ProjectionPhase.NEGOTIATING)2 else 0
    val status get()=snapshot.message
    private val statusObservers=mutableSetOf<(ProjectionState)->Unit>()
    @Volatile var nowPlaying=ProjectionNowPlaying.EMPTY; private set
    private val metadataObservers=mutableSetOf<(ProjectionNowPlaying)->Unit>()
    private var destroying=false
    private var finishing=false
    private val repositoryObserver:()->Unit={ readInputs(fromRepository=true) }
    /** Main thread. Refreshed on USB broadcasts and explicit reads; media notifications reuse it. */
    private var usbDevices:Collection<android.hardware.usb.UsbDevice>?=null
    /** Main thread. Inputs last handed to the worker from a media notification. */
    private var dispatchedInputs:Any?=null
    private val illuminationObserver:()->Unit={
        val settings=HeadunitRepository.get(this)
        val value=settings.display[4]?.takeIf { it in 0..1 }
        val sound=settings.sound
        val audioSettings=if(sound.connected)listOf(sound.volume,sound.values[14],sound.values[15],sound.values[16]) else listOf(null,null,null,null)
        dispatch { if(value!=illumination) {
            illumination=value; if(value!=null) {
                androidAuto.night(value==1)
                val receiver=client
                if(configured && receiver!=null)receiverTask(receiver,{ check(receiver.command(223,value)>=0) })
            }
        }
            if(audioSettings!=observedAudioSettings) {
                observedAudioSettings=audioSettings
                event("audio settings volume=${audioSettings[0]} mixEnabled=${audioSettings[1]} musicMix=${audioSettings[2]} promptMix=${audioSettings[3]}")
            }
            if(settings.driverSide!=observedDriverSide) {
                observedDriverSide=settings.driverSide
                if(!initializing && !destroying && settings.driverSide!=null)receiverLife.accept(ReceiverLivenessEvent.Wake)
            }
        }
    }
    private val usb=object:BroadcastReceiver() {
        override fun onReceive(context:Context,intent:Intent) {
            if(intent.action=="android.media.VOLUME_CHANGED_ACTION") {
                val stream=intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE",-1)
                val before=intent.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE",-1)
                val after=intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE",-1)
                if(snapshot.connected && !snapshot.transport.auto && stream in setOf(0,1,3) && before in 0..255 && after in 0..255 && before!=after) {
                    val volume=HeadunitRepository.get(context).sound.volume
                    event("Android stream volume observed stream=$stream before=$before after=$after headunitVolume=$volume attempt=${snapshot.attempt}")
                }
                return
            }
            readInputs()
        }
    }
    /** Worker tasks run inside a future nobody reads, so failures are logged here instead of disappearing. */
    private fun dispatch(task:()->Unit) {
        if(!worker.isShutdown)worker.execute { if(alive)runCatching(task).onFailure { event("Projection worker task failed (${it.javaClass.simpleName})") } }
    }
    private fun enqueue(event:ProjectionEvent) { dispatch { coordinator.accept(event) } }
    // Diagnostic text never substitutes for connection progress. safeEvent removes free-form text after ": ".
    private fun event(message:String) { ProjectionDiagnostics.record(ProjectionDiagnostics.safeEvent(message)) }
    private fun publish(value:ProjectionState) {
        val previous=snapshot; snapshot=value
        firmware.transition(value)
        if(value.transport.auto && previous.transport!=value.transport) {
            bluetoothTransport.close(); bluetoothTransport.cut(false); clearMetadata()
        }
        ProjectionDiagnostics.session(value.phase!=ProjectionPhase.IDLE && value.phase!=ProjectionPhase.FAILED)
        event("attempt=${value.attempt} ${previous.phase}->${value.phase} transport=${value.transport} retry=${value.retry} connected=${value.connected} failurePhase=${value.failure?.phase}")
        main.post { if(alive) {
            if(!value.connected)releaseFocus() else syncAudioFocus(audio.snapshot)
            if(value.phoneMessage!=null && value.phoneMessage!=previous.phoneMessage)
                android.widget.Toast.makeText(this,value.phoneMessage,android.widget.Toast.LENGTH_LONG).show()
            statusObservers.toList().forEach { it(value) }
        } }
    }
    fun observeStatus(observer:(ProjectionState)->Unit) { statusObservers.add(observer); observer(snapshot) }
    fun unobserveStatus(observer:(ProjectionState)->Unit) { statusObservers.remove(observer) }
    fun observeNowPlaying(observer:(ProjectionNowPlaying)->Unit) { metadataObservers.add(observer); observer(nowPlaying) }
    fun unobserveNowPlaying(observer:(ProjectionNowPlaying)->Unit) { metadataObservers.remove(observer) }
    private fun metadata(update:ProjectionNowPlayingUpdate) {
        event("now playing accepted title=${update.title!=null} artist=${update.artist!=null} album=${update.album!=null} titleText=${!update.title.isNullOrBlank()} artistText=${!update.artist.isNullOrBlank()} albumText=${!update.album.isNullOrBlank()} artwork=${update.artworkPath!=null} duration=${update.durationMs!=null} elapsed=${update.elapsedMs!=null} playback=${update.playbackStatus}")
        nowPlaying=nowPlaying.merge(update)
        if(!snapshot.transport.auto)update.playbackStatus?.let(firmware::playback)
        main.post { if(alive)metadataObservers.toList().forEach { it(nowPlaying) } }
        val media=MediaRepository.get(this)
        listOf(update.title,update.artist,update.album).forEachIndexed { field,text -> if(text!=null)media.systemCommand(23,10,field,strings=arrayOf(text.take(2048))) }
        update.playbackStatus?.let { if(it in 1..2)media.systemCommand(23,10,3,if(it==1)0 else 2) }
        nowPlaying.elapsedMs?.let { position -> nowPlaying.durationMs?.let { duration -> media.systemCommand(23,10,5,position,duration) } }
        update.shuffleMode?.takeIf { it>=0 }?.let { media.systemCommand(23,10,6,it) }
        update.repeatMode?.takeIf { it>=0 }?.let { media.systemCommand(23,10,7,it) }
        update.artworkPath?.let { media.systemCommand(23,10,11,strings=arrayOf(it.take(4096))) }
    }
    private fun clearMetadata() {
        nowPlaying=ProjectionNowPlaying.EMPTY
        val media=MediaRepository.get(this)
        repeat(3) { media.systemCommand(23,10,it,strings=arrayOf("")) }; media.systemCommand(23,10,3,2)
        main.post { metadataObservers.toList().forEach { it(nowPlaying) } }
    }
    fun goHome() { main.post { startActivity(Intent(this,MainActivity::class.java).putExtra("returnHome",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)) } }
    fun carplayMediaKey(keyCode:Int) {
        if(snapshot.connected && keyCode in setOf(126,87,88) || snapshot.connected && keyCode==85 && !nowPlaying.playing)
            MediaRepository.get(this).select(AudioSource.CARPLAY)
        dispatch {
        if(!snapshot.connected)return@dispatch
        if(snapshot.transport.auto)androidAuto.key(keyCode)
        else {
            val fyt=ProjectionHardwareKeys.fromAndroid(keyCode) ?: return@dispatch
            hardwareKey(fyt,true)
        }
    } }
    fun requestConnection() { readInputs(); enqueue(ProjectionEvent.Retry) }
    fun stopSession() { enqueue(ProjectionEvent.Stop) }
    fun relinquishAudio() {
        main.post { audio.media(false); audio.sourceChanged() }
        dispatch {
            if(snapshot.transport.auto)androidAuto.audioEnabled(false)
            else client?.let { receiver -> nativeTask(snapshot.attempt) { receiver.command(216,0) } }
        }
    }
    fun usbPermissionResult(intent:Intent) {
        readInputs()
        val generation=intent.getLongExtra("projectionAttempt",-1)
        if(!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false) && generation>=0)
            enqueue(ProjectionEvent.Failed(generation,"USB permission was denied",false))
        else dispatch { if(snapshot.transport==ProjectionTransport.AUTO_USB && current(snapshot.attempt) && (generation<0 || generation==snapshot.attempt))androidAuto.inputChanged(snapshot.attempt,true,MediaRepository.get(this).projectionSelected()) }
    }
    /**
     * Media notifications come with most Bluetooth and radio state changes, so they reuse the cached USB list and stop
     * here when nothing projection uses has changed. Every other caller refreshes and dispatches.
     */
    private fun readInputs(fromRepository:Boolean=false) {
        if(Looper.myLooper()!=Looper.getMainLooper()) { main.post { if(alive)readInputs(fromRepository) }; return }
        if(initializing)return
        val repository=MediaRepository.get(this)
        val devices=usbDevices.takeIf { fromRepository } ?: getSystemService(UsbManager::class.java).deviceList.values.toList().also { usbDevices=it }
        val physicalWired=when {
            devices.any(ProjectionUsb::applePhone) -> ProjectionTransport.CARPLAY_USB
            devices.any(AndroidAutoUsbReceiver::candidate) -> ProjectionTransport.AUTO_USB
            else -> ProjectionTransport.NONE
        }
        val wired=if(startupNativeState in 1..4 && snapshot.attempt==0L && repository.chosenMode()==PhoneMode.CARPLAY) {
            getSharedPreferences("native-session",MODE_PRIVATE).getString("transport",null)?.let { runCatching { ProjectionTransport.valueOf(it) }.getOrNull() }
                ?.takeIf { it in setOf(ProjectionTransport.CARPLAY_USB,ProjectionTransport.CARPLAY_WIFI) }
                ?: physicalWired.takeIf { it==ProjectionTransport.CARPLAY_USB } ?: ProjectionTransport.CARPLAY_WIFI
        } else physicalWired
        val bt=repository.bluetooth
        val inputs=ProjectionInputs(repository.chosenMode()==PhoneMode.CARPLAY,repository.policy.calling,bt.linked,
            if(bt.linked)bt.address else devices.singleOrNull()?.let { "usb:${it.deviceName}:${it.deviceId}" },wired)
        val identity=bt.localAddress?.takeIf { bt.localName.isNotBlank() }?.let { bt.localName to it }
        val mayPlay=repository.projectionSelected()
        audio.sourceChanged()
        val key=listOf(inputs,identity,mayPlay,bt.address)
        if(fromRepository && key==dispatchedInputs)return
        dispatchedInputs=key
        dispatch {
            val bootstrapChanged=bluetoothIdentity!=identity || observedBootstrapPhone!=bt.address || observedBootstrapLink!=bt.linked
            bluetoothIdentity=identity
            observedBootstrapPhone=bt.address; observedBootstrapLink=bt.linked
            val physical=if(androidAuto.awaitingAccessory && inputs.wired==ProjectionTransport.NONE)inputs.copy(wired=ProjectionTransport.AUTO_USB) else inputs
            val actual=physical.copy(selected=physical.selected && ignitionOn)
            if(!bt.linked)wirelessRequestPhone=null
            if(setupIssue!=null) { coordinator.accept(ProjectionEvent.SetupFailure(setupIssue!!)); return@dispatch }
            coordinator.accept(ProjectionEvent.Inputs(actual))
            if(::autoHandover.isInitialized)autoHandover.inputsChanged()
            if(bootstrapChanged && identity!=null)coordinator.accept(ProjectionEvent.BluetoothInputsChanged(snapshot.attempt))
            releaseUnselectedSession()
            if(resumeAfterWake && ignitionOn) { resumeAfterWake=false; coordinator.accept(ProjectionEvent.Retry) }
            bluetoothTransport.sync(snapshot.attempt,bt.address,bt.linked,snapshot.transport==ProjectionTransport.CARPLAY_WIFI)
            if(snapshot.transport.auto)androidAuto.calling(actual.calling)
            if(snapshot.transport==ProjectionTransport.AUTO_USB && snapshot.phase !in setOf(ProjectionPhase.STOPPING,ProjectionPhase.FAILED,ProjectionPhase.IDLE,ProjectionPhase.RETRYING))
                androidAuto.inputChanged(snapshot.attempt,actual.selected,mayPlay)
            if(snapshot.connected && snapshot.transport==ProjectionTransport.AUTO_WIFI)androidAuto.inputChanged(snapshot.attempt,actual.selected,mayPlay)
            if(configured && identity!=null && identity!=sentIdentity) {
                val receiver=client
                if(receiver!=null)receiverTask(receiver,{ check(receiver.bluetoothIdentity(identity.first,identity.second)>=0) }) { sentIdentity=identity }
            }
        }
    }
    fun attach(surface:Surface?) {
        if(!alive)return
        output=surface; video?.setSurface(if(screenVisible)surface else null)
        dispatch {
            androidAuto.surface(if(screenVisible)surface else null)
            val receiver=client
            if(configured && !snapshot.transport.auto && receiver!=null)receiverTask(receiver,{ check(receiver.command(210,if(surface==null || !screenVisible)2 else 3)>=0) })
        }
    }
    fun detach(surface:Surface) { if(output===surface)attach(null) }
    fun touch(x:Int,y:Int,phase:TouchPhase) { if(alive)touchLane.offer(ProjectionTouch(x.coerceIn(0,1279),y.coerceIn(0,631),phase)) }
    /**
     * Touch thread. Reads only volatile session state, so touches skip the coordinator and receiver command queues.
     * A failed touch is logged; receiver loss is detected by Binder death and session supervision.
     */
    private val touchLane=ProjectionTouchLane { touch ->
        val receiver=client
        if(configured && receiver!=null && !snapshot.transport.auto && current(snapshot.attempt))
            runCatching { receiver.command(202,touch.x,touch.y,if(touch.phase==TouchPhase.RELEASE)0 else 1) }
                .onFailure { event("CarPlay touch failed (${receiverRootCause(it).javaClass.simpleName})") }
    }
    fun androidAutoTouch(motion:MotionEvent) {
        if(!alive)return
        val copy=MotionEvent.obtain(motion)
        worker.execute { try { if(alive)androidAuto.touch(copy) } finally { copy.recycle() } }
    }
    private lateinit var foregroundNotification:Notification
    private var gpsForegroundOwner:Any?=null
    private fun foreground(location:Boolean) {
        if(Build.VERSION.SDK_INT>=29) {
            val base=if(Build.VERSION.SDK_INT>=34)android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            startForeground(18,foregroundNotification,base or if(location)android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        } else startForeground(18,foregroundNotification)
    }
    internal fun acquireGpsForeground(owner:Any):Boolean {
        if(instance!==this || gpsForegroundOwner!=null && gpsForegroundOwner!==owner)return false
        return runCatching { foreground(true); gpsForegroundOwner=owner; true }.getOrDefault(false)
    }
    internal fun releaseGpsForeground(owner:Any) {
        if(gpsForegroundOwner!==owner)return
        gpsForegroundOwner=null
        if(instance===this)runCatching { foreground(false) }
    }
    override fun onCreate() {
        super.onCreate()
        ProjectionDiagnostics.start(this)
        val notifications=getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("projection","Phone connection",NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).putExtra("projection",true),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        foregroundNotification=Notification.Builder(this,"projection").setSmallIcon(R.drawable.climate_smartphone).setContentTitle("Crown phone connection")
            .setContentText("Phone receiver is active").setContentIntent(open).setOngoing(true).build()
        foreground(false)
        coordinator=ProjectionCoordinator(SystemClock::elapsedRealtime,::effect,::publish,cooldowns)
        receiverLife=ReceiverLiveness(::receiverEffect)
        manager=getSystemService(AudioManager::class.java)
        audio=FytProjectionAudio(this,::event) { value -> main.post { if(alive)syncAudioFocus(value) } }.also { it.start() }
        firmware=FytProjectionFirmwareStatus(this,::event).also { it.start() }
        bluetoothTransport=CarplayBluetoothTransport(this,::dispatch,{ id ->
            alive && snapshot.attempt==id && !snapshot.transport.auto &&
                snapshot.phase !in setOf(ProjectionPhase.IDLE,ProjectionPhase.FAILED,ProjectionPhase.RETRYING)
        },{ id,state -> client?.let { receiver ->
            if(state=="SS" && snapshot.attempt==id && snapshot.phase==ProjectionPhase.STOPPING)nativeIo.execute {
                if(alive && client===receiver && snapshot.attempt==id && snapshot.phase==ProjectionPhase.STOPPING)
                    runCatching { check(receiver.bluetoothState(state)>=0) }.onFailure {
                        event("Native Bluetooth close acknowledgement failed (${receiverRootCause(it).javaClass.simpleName})")
                    }
            } else nativeTask(id) { check(receiver.bluetoothState(state)>=0) }
        } },
            { id,bytes -> client?.let { receiver -> nativeTask(id) { check(receiver.bluetoothBytes(bytes)>=0) } } },
            { id,message -> enqueue(ProjectionEvent.Failed(id,message,false)) }).also { it.start() }
        controls=FytProjectionControls(this,{ key -> dispatch { hardwareKey(key) } },{ on -> dispatch {
            screenVisible=on; video?.setSurface(if(on)output else null); androidAuto.surface(if(on)output else null)
            client?.let { receiver -> receiverTask(receiver,{ check(receiver.command(210,if(on && output!=null)3 else 2)>=0) }) }
        } },{ on -> dispatch {
            val was=ignitionOn; ignitionOn=on
            if(on && !was) { receiverLife.accept(ReceiverLivenessEvent.Wake); resumeAfterWake=true; readInputs() }
            else if(!on && was) { coordinator.accept(ProjectionEvent.Stop); readInputs() }
        } },{active ->dispatch {
            val desired=if(::audio.isInitialized)audio.snapshot.navigationRoute else false
            event("FYT mixer feedback navigation=$active desired=$desired attempt=${snapshot.attempt}")
        } }).also { it.start() }
        wireless=WirelessHotspot(this,main,::dispatch,{ generation,config,network ->
            event("hotspot-ready attempt=$generation configuredBand=${network.band} configuredChannel=${network.channel}")
            if(current(generation)) { autoWifiConfig=config; autoNetwork=network; enqueue(ProjectionEvent.HotspotReady(generation)) }
            else wireless.stop(false) { }
        },{ generation,message,recoverable -> enqueue(ProjectionEvent.Failed(generation,message,recoverable)) },
            { generation -> enqueue(ProjectionEvent.Failed(generation,"Projection access point was lost")) })
        androidAuto=AndroidAutoUsbReceiver(this,::dispatch,worker,::event,{ generation,state ->
            if(state>0 && current(generation))illumination?.let { androidAuto.night(it==1) }
            if(state==4) { autoWireless.sessionConnected(); enqueue(ProjectionEvent.Connected(generation)) }
            else if(state>0)enqueue(ProjectionEvent.Progress(generation,"auto-session-$state"))
        },{ generation,milestone -> enqueue(ProjectionEvent.Progress(generation,milestone)) },
            { generation,message -> enqueue(ProjectionEvent.Failed(generation,message)) },{ generation,kind,active -> main.post {
                if(!alive || generation!=snapshot.attempt || kind!="reset" && !current(generation))return@post
                if(kind=="reset")releaseFocus()
                else when(kind) {
                    "media" -> audio.media(active)
                    "voice1", "navigation" -> audio.navigation(active,"auto-guidance")
                    "voice2", "assistant" -> audio.voice(active,kind)
                }
            } },nowPlaying={ generation,update -> dispatch { if(current(generation) && snapshot.transport.auto)metadata(update) } },
            phoneNotice={ generation,message -> enqueue(ProjectionEvent.AutoPhoneNotice(generation,message)) },
            switchPhone={generation,device,done ->autoHandover.request(generation,device,done)},
            switchReply={_,request,status,reply ->if(!autoHandover.respond(request.id,status,reply))reply(status)},
            returnHome={ generation -> dispatch { if(current(generation) && snapshot.transport.auto)goHome() } })
        autoWireless=AndroidAutoWirelessReceiver(this,::dispatch,worker,::event,
            { generation -> if(autoHandover.handles(generation)) {
                autoHandover.verified(generation);autoNetwork?.let {autoWireless.networkReady(generation,it)}
            } else enqueue(ProjectionEvent.AutoVerified(generation)) },
            { generation,milestone -> enqueue(ProjectionEvent.Progress(generation,milestone)) },
            { generation,message,negotiating -> if(autoHandover.handles(generation))autoHandover.discoveryFailed(generation)
                else if(negotiating)enqueue(ProjectionEvent.Failed(generation,message)) else event("Android Auto discovery unavailable") },{ generation,socket,network ->
                if(autoHandover.handles(generation))autoHandover.connection(generation,AutoHandoverConnection(socket,network))
                else if(current(generation) && snapshot.transport==ProjectionTransport.AUTO_WIFI) {
                    runCatching { androidAuto.surface(if(screenVisible)output else null); androidAuto.startWireless(generation,socket,network,MediaRepository.get(this).projectionSelected()) }
                        .onFailure { socket.close(); enqueue(ProjectionEvent.Failed(generation,"Android Auto session setup failed")) }
                } else socket.close()
            })
        autoHandover=AutoPhoneHandover({
            val repository=MediaRepository.get(this)
            val wirelessOrigin=snapshot.transport==ProjectionTransport.AUTO_WIFI
            AutoHandoverInputs(snapshot.attempt,alive && ignitionOn && snapshot.connected && snapshot.transport.auto &&
                repository.chosenMode()==PhoneMode.CARPLAY,repository.policy.calling,repository.bluetooth,
                if(wirelessOrigin)autoWireless.currentPhoneAddress else androidAuto.phoneAddress,wirelessOrigin)
        },{generation,device ->autoWireless.prepareNext(generation,device.address)},
            {address,allowed ->MediaRepository.get(this).connectProjectionPhone(address,allowed)},
            {autoWireless.cancelNext()},{clean ->autoWireless.commitNext(clean)},
            {response,done ->androidAuto.stopAfterResponse(response,done)},
            {device,connection ->
                val repository=MediaRepository.get(this)
                if(!repository.continueProjectionForPhone(device.address))false else {
                    clearMetadata();main.post { releaseFocus() }
                    coordinator.accept(ProjectionEvent.AutoHandover(snapshot.attempt))
                    snapshot.phase==ProjectionPhase.NEGOTIATING && runCatching {
                        androidAuto.surface(if(screenVisible)output else null)
                        androidAuto.startWireless(snapshot.attempt,connection.socket,connection.network,repository.projectionSelected())
                    }.isSuccess
                }
            },{delay,job ->handoverDeadline?.cancel(false);handoverDeadline=worker.schedule(job,delay,java.util.concurrent.TimeUnit.MILLISECONDS)},
            {handoverDeadline?.cancel(false);handoverDeadline=null},
            {message ->enqueue(ProjectionEvent.Failed(snapshot.attempt,message,false))})
        instance=this; availability.toList().forEach { it(this) }
        // Register every input before its initial snapshot. Reconcile devices present at service creation.
        val filter=IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_UUID)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction("android.media.VOLUME_CHANGED_ACTION")
        }
        if(Build.VERSION.SDK_INT>=33)registerReceiver(usb,filter,Context.RECEIVER_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(usb,filter)
        MediaRepository.get(this).observe(repositoryObserver)
        HeadunitRepository.get(this).observe(illuminationObserver)
        dispatch {
            val recovery=StartupRecoveryGate { alive && !destroying && retiring!==this }
            fun initialized(clean:Boolean,issue:String?=null) {
                if(!recovery.finish())return
                main.post {
                    if(!alive || destroying || retiring===this)return@post
                    initializing=false
                    if(!clean)setupIssue=issue ?: "Previous phone receiver or hotspot could not be released; restart Crown and verify setup"
                    readInputs(); illuminationObserver()
                    if(clean)dispatch { receiverLife.accept(ReceiverLivenessEvent.Start) }
                }
            }
            val deadline=worker.schedule({ initialized(false) },10,TimeUnit.SECONDS)
            fun ownership()=StartupReceiverOwnership.probe(NativeProjectionClient::find,NativeProjectionClient::state)
            fun recover() { nativeIo.execute {
                val result=ownership()
                dispatch {
                    if(!recovery.pending)return@dispatch
                    when(result) {
                        is StartupReceiverOwnership.Active -> { startupNativeState=result.state; deadline.cancel(false); initialized(true) }
                        StartupReceiverOwnership.Idle -> wireless.recoverAbandoned { clean ->
                            if(recovery.pending) { deadline.cancel(false); initialized(clean); if(clean)wireless.restore() }
                        }
                        StartupReceiverOwnership.Missing -> {
                            deadline.cancel(false)
                            initialized(!wireless.hasOwnedAp, "Native receiver is missing; retained hotspot ownership cannot be verified. Restore receiver access before recovery")
                        }
                        is StartupReceiverOwnership.Unknown -> { deadline.cancel(false); initialized(false,result.message) }
                    }
                }
            } }
            val previous=retiring
            if(previous!=null && previous!==this)previous.released.whenComplete { clean,_ -> dispatch {
                if(clean==true)recover() else nativeIo.execute {
                    val result=ownership()
                    dispatch {
                        if(!recovery.pending)return@dispatch
                        if(result==StartupReceiverOwnership.Idle) { if(retiring===previous)retiring=null; recover() }
                        else { deadline.cancel(false); initialized(false,(result as? StartupReceiverOwnership.Unknown)?.message) }
                    }
                }
            } } else recover()
        }
    }
    private fun current(generation:Long)=alive && snapshot.attempt==generation && snapshot.phase !in setOf(ProjectionPhase.IDLE,ProjectionPhase.FAILED,ProjectionPhase.STOPPING,ProjectionPhase.RETRYING)
    private fun nativeTask(generation:Long,task:()->Unit) { nativeTask(generation,task,{}) }
    private fun nativeTask(generation:Long,task:()->Unit,done:()->Unit) {
        nativeIo.execute {
            if(!current(generation))return@execute
            runCatching(task).fold({ dispatch { if(current(generation))done() } },{ failure ->
                enqueue(ProjectionEvent.Failed(generation,"Native receiver operation failed (${(failure.cause ?: failure).javaClass.simpleName})"))
            })
        }
    }
    private fun receiverTask(receiver:NativeProjectionClient,task:()->Unit,done:()->Unit={}) {
        nativeIo.execute {
            if(!alive || client!==receiver || destroying)return@execute
            runCatching(task).fold({ dispatch { if(client===receiver)done() } },{ failure ->
                event("Receiver background operation failed (${receiverRootCause(failure).javaClass.simpleName})")
            })
        }
    }
    private fun receiverEffect(value:ReceiverLivenessEffect) {
        when(value) {
            is ReceiverLivenessEffect.Lookup -> warmReceiver(value.epoch)
            is ReceiverLivenessEffect.Schedule -> {
                bindingTask?.cancel(false)
                bindingTask=worker.schedule({ bindingTask=null; receiverLife.accept(ReceiverLivenessEvent.Recheck(value.epoch)) },value.delayMs,TimeUnit.MILLISECONDS)
            }
            is ReceiverLivenessEffect.Issue -> {
                receiverIssue=value.message
                receiverWaitingAttempt?.takeIf(::current)?.let { coordinator.accept(ProjectionEvent.Failed(it,value.message,false)) }
            }
            ReceiverLivenessEffect.Cancel -> { bindingTask?.cancel(false); bindingTask=null }
            ReceiverLivenessEffect.Available -> {
                receiverIssue=null
                val waiting=receiverWaitingAttempt?.takeIf(::current)
                if(waiting!=null)deliverReceiver(waiting)
                else if(snapshot.phase==ProjectionPhase.FAILED && snapshot.failure?.phase==ProjectionPhase.PREPARING_RECEIVER && setupIssue==null)
                    coordinator.accept(ProjectionEvent.Retry)
            }
            ReceiverLivenessEffect.Lost -> {
                nativeCalling=false; unselectedSessionPending=false
                client?.close(); client=null; configured=false; configuredDriverSide=null; configuredFrameRate=null; listener=null; sentIdentity=null
                video?.close(); video=null; bluetoothTransport.close(); bluetoothTransport.cut(false)
                if(!snapshot.transport.auto)clearMetadata()
                if(!snapshot.transport.auto)firmware.reset()
                if(current(snapshot.attempt) && !snapshot.transport.auto)coordinator.accept(ProjectionEvent.ReceiverDied(snapshot.attempt))
                nativeAutoStopped=true; nativeAutoCompletion?.let { nativeAutoCompletion=null; it() }
            }
        }
    }
    private fun warmReceiver(epoch:Long) {
        if(destroying || initializing || !receiverLife.current(epoch))return
        if(!ignitionOn) { receiverLife.accept(ReceiverLivenessEvent.Missing(epoch)); return }
        if(!stockDisabled(this)) { receiverLife.accept(ReceiverLivenessEvent.Failed(epoch,"Disable the stock Car Link frontend during setup")); return }
        val identity=bluetoothIdentity; val lighting=illumination
        val driverSide=HeadunitRepository.get(this).driverSide
        val frameRate=ProjectionSettings.frameRate(this)
        nativeIo.execute {
            if(!alive || destroying || !receiverLife.current(epoch))return@execute
            val found=NativeReceiverSupervision(NativeProjectionClient::find,NativeProjectionStartup::request,
                { alive && !destroying && receiverLife.current(epoch) }).check()
            val value=when(found) {
                is NativeReceiverLookup.Ready -> found.receiver
                is NativeReceiverLookup.Recheck -> {
                    event("receiverEpoch=$epoch native-start=requested recheckMs=800")
                    dispatch { receiverLife.accept(ReceiverLivenessEvent.Missing(epoch)) }; return@execute
                }
                is NativeReceiverLookup.Failed -> { dispatch { receiverLife.accept(ReceiverLivenessEvent.Failed(epoch,found.message)) }; return@execute }
                NativeReceiverLookup.Canceled -> return@execute
            }
            if(!alive || destroying || !receiverLife.current(epoch)) { value.close(); return@execute }
            val notices=mutableListOf<NativeProjectionNotification>()
            var preparedDriverSide:Int?=null
            var preparedFrameRate:Int?=null
            var existingState=0
            var stage="Binder death registration"
            runCatching {
                value.onDeath { dispatch { if(client===value)receiverLife.accept(ReceiverLivenessEvent.Died(epoch)) } }
                val callbacks=ProjectionListener(event={ code,message ->if(code==113)event("native metadata callback receiverEpoch=$epoch $message") },typed={ notice -> dispatch {
                    if(receiverLife.current(epoch) && !destroying) {
                        if(notice is NativeProjectionNotification.Call)nativeCalling=notice.active
                        if(client===value)enqueueNative(snapshot.attempt,notice)
                        else if(notices.size<64)notices.add(notice)
                    }
                } })
                stage="listener registration"; check(value.registerListener(callbacks)==1)
                stage="session state (215)"; val state=value.state()
                existingState=state
                if(state==0) {
                    if(driverSide==null) { value.close(); dispatch { receiverLife.accept(ReceiverLivenessEvent.Missing(epoch)) }; return@execute }
                    stage="receiver configuration"
                    configureIdle(value,driverSide,frameRate)
                    preparedDriverSide=driverSide; preparedFrameRate=frameRate
                }
                stage="Bluetooth identity (226)"; identity?.let { check(value.bluetoothIdentity(it.first,it.second)>=0) }
                stage="illumination (223)"; lighting?.let { check(value.command(223,it)>=0) }
                stage="video surface (210)"; check(value.command(210,if(output==null || !screenVisible)2 else 3)>=0)
                callbacks
            }.fold({ callbacks -> dispatch {
                if(!receiverLife.current(epoch) || destroying) { value.close(); return@dispatch }
                client=value; listener=callbacks; configured=true; configuredDriverSide=preparedDriverSide; configuredFrameRate=preparedFrameRate; sentIdentity=identity
                if(video==null)video=ProjectionVideoReceiver(if(screenVisible)output else null,ProjectionViewport(),::event,
                    failed={ attempt,message -> dispatch { if(client===value && current(attempt) && !snapshot.transport.auto)coordinator.accept(ProjectionEvent.Failed(attempt,message)) } },
                    attempt={ snapshot.attempt.takeIf { current(it) && !snapshot.transport.auto } }).also { it.start() }
                bluetoothTransport.receiverReady()
                receiverLife.accept(ReceiverLivenessEvent.Ready(epoch))
                if(existingState in 1..4 && snapshot.phase==ProjectionPhase.IDLE && MediaRepository.get(this).chosenMode()==PhoneMode.BLUETOOTH) {
                    unselectedSessionPending=true; releaseUnselectedSession()
                }
                if(current(snapshot.attempt)) {
                    val bt=MediaRepository.get(this).bluetooth; bluetoothTransport.sync(snapshot.attempt,bt.address,bt.linked,snapshot.transport==ProjectionTransport.CARPLAY_WIFI)
                    notices.toList().forEach { enqueueNative(snapshot.attempt,it) }
                }
            } },{ failure ->
                value.close()
                val detail=(failure as? NativeReceiverSetupException)?.step ?: stage
                val cause=receiverRootCause((failure as? NativeReceiverSetupException)?.cause ?: failure)
                dispatch { receiverLife.accept(ReceiverLivenessEvent.Failed(epoch,"CarPlay $detail failed (${cause.javaClass.simpleName})")) }
            })
        }
    }
    /** Native lane. Full idle receiver setup (201/220/218/213/214/219/223); branding is best-effort like the factory client. */
    private fun configureIdle(receiver:NativeProjectionClient,driverSide:Int,frameRate:Int) {
        val branding=runCatching { NativeProjectionBranding.prepare(this) }.onFailure {
            event("CarPlay Home branding unavailable (${it.javaClass.simpleName})")
        }.getOrNull()
        receiver.configure(ProjectionViewport(fps=frameRate),driverSide,branding,::event)
    }
    private fun bindReceiver(generation:Long) {
        if(!current(generation))return
        receiverWaitingAttempt=generation
        if(receiverLife.availability==ReceiverAvailability.READY && configured)deliverReceiver(generation)
        else if(receiverIssue!=null)coordinator.accept(ProjectionEvent.Failed(generation,receiverIssue!!,false))
        else receiverLife.accept(ReceiverLivenessEvent.Wake)
    }
    private fun deliverReceiver(generation:Long) {
        val receiver=client ?: return
        val driverSide=HeadunitRepository.get(this).driverSide
        val previousSide=configuredDriverSide
        val frameRate=ProjectionSettings.frameRate(this); val previousFrameRate=configuredFrameRate
        val identity=bluetoothIdentity; val lighting=illumination; val shown=output!=null && screenVisible
        nativeIo.execute {
            if(!current(generation) || client!==receiver)return@execute
            runCatching {
                val state=receiver.state()
                // A changed frame rate needs the full idle configuration sequence; 218 is rejected by an initialized receiver.
                val reconfigure=state==0 && frameRate!=previousFrameRate && driverSide!=null
                if(reconfigure) {
                    configureIdle(receiver,driverSide,frameRate)
                    identity?.let { check(receiver.bluetoothIdentity(it.first,it.second)>=0) }
                    lighting?.let { check(receiver.command(223,it)>=0) }
                    check(receiver.command(210,if(shown)3 else 2)>=0)
                    event("attempt=$generation receiver reconfigured frameRate=$frameRate")
                } else if(state==0 && driverSide!=null && driverSide!=previousSide)check(receiver.command(214,driverSide)>=0)
                state to reconfigure
            }.fold({ (state,reconfigured) -> dispatch {
                if(!current(generation) || client!==receiver)return@dispatch
                if(state==0 && driverSide!=null)configuredDriverSide=driverSide
                if(reconfigured) { configuredFrameRate=frameRate; sentIdentity=identity }
                // Teardown detaches the video surface; a new attempt on the same projection page needs it back.
                video?.setSurface(if(screenVisible)output else null)
                var transport:ProjectionTransport?=null
                if(state in 1..4) {
                    val saved=getSharedPreferences("native-session",MODE_PRIVATE).getString("transport",null)
                    transport=saved?.let { runCatching { ProjectionTransport.valueOf(it) }.getOrNull() }?.takeIf { !it.auto && it!=ProjectionTransport.NONE }
                    if(transport==null)transport=if(wireless.adopt(generation))ProjectionTransport.CARPLAY_WIFI else snapshot.transport
                    else if(transport==ProjectionTransport.CARPLAY_WIFI)wireless.adopt(generation)
                }
                coordinator.accept(ProjectionEvent.ReceiverReady(generation,state,transport))
                if(state in 1..4)firmware.nativeConnection(state)
                if(state in 1..4 && !snapshot.transport.auto)autoWireless.stop()
                val bt=MediaRepository.get(this).bluetooth; bluetoothTransport.sync(generation,bt.address,bt.linked,snapshot.transport==ProjectionTransport.CARPLAY_WIFI)
                if(state==0 && bt.linked && bt.address!=null && wirelessRequestPhone==bt.address)
                    coordinator.accept(ProjectionEvent.WirelessRequest(generation))
            } },{ failure -> enqueue(ProjectionEvent.Failed(generation,"CarPlay session state lookup failed (${receiverRootCause(failure).javaClass.simpleName})")) })
        }
    }
    private fun enqueueNative(generation:Long,notice:NativeProjectionNotification) { dispatch {
        when(notice) {
            is NativeProjectionNotification.Connection -> event("native-connection attempt=$generation state=${notice.state}")
            is NativeProjectionNotification.Audio -> event("native-audio attempt=$generation state=${notice.state}")
            is NativeProjectionNotification.Call -> event("native-call attempt=$generation state=${notice.state}")
            is NativeProjectionNotification.Voice -> event("native-voice attempt=$generation active=${notice.active}")
            is NativeProjectionNotification.Hotspot -> event("native-hotspot attempt=$generation open=${notice.open}")
            is NativeProjectionNotification.PhoneCapability -> event("native-phone-capability attempt=$generation state=${notice.state}")
            is NativeProjectionNotification.BluetoothConnection -> event("native-bluetooth-connection attempt=$generation state=${notice.state}")
            is NativeProjectionNotification.BluetoothControl -> event("native-bluetooth-control attempt=$generation control=${notice.control}")
            else -> Unit
        }
        if(notice is NativeProjectionNotification.Call) { nativeCalling=notice.active; if(!notice.active)releaseUnselectedSession() }
        if(notice is NativeProjectionNotification.Connection && notice.state==0)unselectedSessionPending=false
        if(notice is NativeProjectionNotification.WirelessRequest && notice.requested) {
            val bt=MediaRepository.get(this).bluetooth
            if(bt.linked)wirelessRequestPhone=bt.address
        }
        if(notice is NativeProjectionNotification.WirelessRequest)
            event("attempt=$generation notification=109 requested=${notice.requested} phase=${snapshot.phase}")
        if(generation==snapshot.attempt && snapshot.phase==ProjectionPhase.STOPPING && notice is NativeProjectionNotification.Connection && notice.state==0) {
            if(!snapshot.transport.auto)firmware.nativeConnection(0)
            nativeStopObserved=true; nativeStopCompletion?.let { nativeStopCompletion=null; it(true) }; return@dispatch
        }
        if(!current(generation)) {
            if(notice is NativeProjectionNotification.NowPlaying || notice==NativeProjectionNotification.NowPlayingReady)
                event("native metadata ignored attempt=$generation current=${snapshot.attempt} phase=${snapshot.phase}")
            return@dispatch
        }
        if(snapshot.transport.auto) {
            if(notice is NativeProjectionNotification.Connection && notice.state==0) {
                nativeAutoStopped=true; nativeAutoCompletion?.let { nativeAutoCompletion=null; it() }
            }
            return@dispatch
        }
        when(notice) {
            is NativeProjectionNotification.Connection -> { firmware.nativeConnection(notice.state); when(notice.state) {
                4 -> { coordinator.accept(ProjectionEvent.Connected(generation)); if(snapshot.connected)autoWireless.stop() }
                0 -> if(snapshot.connected)coordinator.accept(ProjectionEvent.Failed(generation,"CarPlay transport disconnected"))
                in 1..3 -> coordinator.accept(ProjectionEvent.Progress(generation,"carplay-state-${notice.state}"))
            } }
            is NativeProjectionNotification.WirelessRequest -> if(notice.requested)coordinator.accept(ProjectionEvent.WirelessRequest(generation))
            is NativeProjectionNotification.Hotspot -> coordinator.accept(ProjectionEvent.HotspotControl(generation,notice.open))
            is NativeProjectionNotification.Audio -> { firmware.audio(notice.state); main.post {
                if(current(generation))audio.carplayAudio(notice.state)
            } }
            is NativeProjectionNotification.Call -> { firmware.call(notice.state); main.post {
                if(current(generation)) {
                    val repository=MediaRepository.get(this)
                    audio.call(notice.active); repository.projectionCall(notice.active)
                }
            } }
            is NativeProjectionNotification.Voice -> main.post { if(current(generation))audio.voice(notice.active) }
            NativeProjectionNotification.ReturnHome -> goHome()
            NativeProjectionNotification.ReturnProjection -> {
                // OEM action 15 can select projection audio during guidance while its UI is visible.
                // Retain Crown's explicit source choice and never bring video forward over Home/FM.
                if(snapshot.connected && output!=null && audio.snapshot.navigationFocus)
                    client?.let { receiver -> receiverTask(receiver,{ check(receiver.command(210,if(screenVisible)3 else 2)>=0) }) }
            }
            NativeProjectionNotification.UsbStartRequest -> {
                // The OEM event shares the USB scanner's start path. Reconcile attachment/readiness;
                // the coordinator still owns the single start and rejects duplicates.
                if(snapshot.transport==ProjectionTransport.CARPLAY_USB && !snapshot.connected)readInputs()
            }
            is NativeProjectionNotification.Diagnostic -> event("Native notification=${notice.notification} code=${notice.code} value=${notice.value}")
            NativeProjectionNotification.NowPlayingReady -> firmware.nowPlayingReady()
            is NativeProjectionNotification.NowPlaying -> metadata(notice.update)
            is NativeProjectionNotification.BluetoothControl -> when(notice.control) {
                ProjectionBluetoothControl.OPEN -> bluetoothTransport.open(generation,MediaRepository.get(this).bluetooth.address)
                ProjectionBluetoothControl.CLOSE -> bluetoothTransport.close()
                ProjectionBluetoothControl.CUT -> bluetoothTransport.cut(true)
            }
            is NativeProjectionNotification.BluetoothWrite -> bluetoothTransport.write(generation,notice.bytes)
            is NativeProjectionNotification.CapabilityError -> coordinator.accept(ProjectionEvent.Failed(generation,notice.capability,false))
            is NativeProjectionNotification.PhoneCapability -> coordinator.accept(ProjectionEvent.PhoneNotice(generation,ProjectionPhoneFeedback.fromCapability(notice.state)?.message))
            is NativeProjectionNotification.BluetoothConnection -> Unit
        }
    } }
    private fun releaseUnselectedSession() {
        if(!unselectedSessionPending || nativeCalling || snapshot.phase!=ProjectionPhase.IDLE)return
        val repository=MediaRepository.get(this)
        if(repository.policy.calling || repository.chosenMode()!=PhoneMode.BLUETOOTH)return
        unselectedSessionPending=false
        val transport=if(wireless.adopt(snapshot.attempt+1))ProjectionTransport.CARPLAY_WIFI else ProjectionTransport.CARPLAY_USB
        coordinator.accept(ProjectionEvent.UnselectedNativeSession(transport))
    }
    private fun effect(value:ProjectionEffect) {
        when(value) {
            is ProjectionEffect.Schedule -> { timers.remove(value.timer)?.cancel(false); timers[value.timer]=worker.schedule({ coordinator.accept(ProjectionEvent.Timeout(value.attempt,value.timer)) },value.delayMs,TimeUnit.MILLISECONDS) }
            is ProjectionEffect.Cancel -> timers.remove(value.timer)?.cancel(false)
            ProjectionEffect.CancelAll -> { timers.values.forEach { it.cancel(false) }; timers.clear() }
            is ProjectionEffect.PrepareReceiver -> bindReceiver(value.attempt)
            is ProjectionEffect.SyncCarplayBluetooth -> {
                val receiver=client ?: return
                val identity=bluetoothIdentity ?: return
                val generation=value.attempt
                fun eligible()=current(generation) && !nativeCalling && client===receiver && snapshot.transport==ProjectionTransport.CARPLAY_WIFI &&
                    snapshot.phase==ProjectionPhase.WAITING_FOR_PHONE
                nativeIo.execute {
                    if(!eligible())return@execute
                    runCatching {
                        // Factory refreshes 226 after every idle receiver activation.
                        // Native wireless capability is cached across clean stops.
                        if(receiver.state()!=0 || !eligible())return@runCatching
                        check(receiver.bluetoothIdentity(identity.first,identity.second)>=0)
                        event("attempt=$generation command=226 bootstrap-refresh accepted")
                        dispatch {
                            if(eligible()) {
                                sentIdentity=identity
                                val bt=MediaRepository.get(this).bluetooth
                                bluetoothTransport.receiverReady(); bluetoothTransport.sync(generation,bt.address,bt.linked,snapshot.transport==ProjectionTransport.CARPLAY_WIFI)
                            }
                        }
                    }.onFailure { failure ->
                        enqueue(ProjectionEvent.Failed(generation,"CarPlay Bluetooth bootstrap (226) failed (${receiverRootCause(failure).javaClass.simpleName})"))
                    }
                }
            }
            is ProjectionEffect.DiscoverAuto -> autoWireless.start(value.attempt,MediaRepository.get(this).bluetooth.address,HotspotPolicy.BAND_5GHZ)
            is ProjectionEffect.PrepareUsb -> androidAuto.inputChanged(value.attempt,true,MediaRepository.get(this).projectionSelected())
            is ProjectionEffect.OpenHotspot -> wireless.ensure(value.attempt)
            is ProjectionEffect.ConfigureWifi -> {
                val config=autoWifiConfig; val network=autoNetwork; val receiver=client
                if(config==null || network==null) { coordinator.accept(ProjectionEvent.Failed(value.attempt,"Projection network configuration unavailable")); return }
                if(value.transport==ProjectionTransport.AUTO_WIFI) {
                    if(receiver!=null) {
                        nativeAutoStopped=false; nativeAutoCompletion=null
                        var idle=false
                        nativeTask(value.attempt,{ check(receiver.command(201,0)>=0); idle=receiver.state()==0 }) {
                            if(snapshot.transport==ProjectionTransport.AUTO_WIFI) {
                                if(idle || nativeAutoStopped)autoWireless.networkReady(value.attempt,network)
                                else nativeAutoCompletion={ autoWireless.networkReady(value.attempt,network) }
                            }
                        }
                    } else autoWireless.networkReady(value.attempt,network)
                } else if(receiver!=null)nativeTask(value.attempt,{
                    check(receiver.wirelessNetwork(network.channel,2,network.band,network.ssid,network.password)>=0)
                    event("attempt=${value.attempt} command=225 accepted")
                }) { coordinator.accept(ProjectionEvent.WifiConfigured(value.attempt)) }
            }
            is ProjectionEffect.StartCarplay -> {
                val receiver=client ?: return
                nativeIo.execute {
                    if(!current(value.attempt) || client!==receiver)return@execute
                    // Factory 227 is an idle wired preflight, never a wireless/adoption probe.
                    val preflight=runCatching { if(value.wireless)null else receiver.startPreflight() }
                    dispatch {
                        if(!current(value.attempt) || client!==receiver)return@dispatch
                        if(preflight.isFailure) {
                            coordinator.accept(ProjectionEvent.Failed(value.attempt,"CarPlay wired start check (227) failed (${receiverRootCause(preflight.exceptionOrNull()!!).javaClass.simpleName})",false))
                            return@dispatch
                        }
                        val result=preflight.getOrNull()
                        if(result!=null && !result.allowed) {
                            val message=if(!result.receiverEnabled) "Factory CarPlay is disabled; enable it in headunit setup"
                                else "Native CarPlay wired start check returned status ${result.status}. Check the headunit's CarPlay setup, then Retry."
                            coordinator.accept(ProjectionEvent.Failed(value.attempt,message,false)); return@dispatch
                        }
                        if(result!=null)event("attempt=${value.attempt} command=227 status=${result.status}")
                        getSharedPreferences("native-session",MODE_PRIVATE).edit().putString("transport",snapshot.transport.name).apply()
                        main.post {
                            if(!current(value.attempt) || client!==receiver)return@post
                            val repository=MediaRepository.get(this)
                            if(repository.projectionSelected() && repository.bluetooth.playing)repository.btCommand(3)
                            nativeTask(value.attempt,{
                                receiver.applyAudioOff(); check(receiver.command(200,if(value.wireless)1 else 0)>=0)
                                event("attempt=${value.attempt} command=200 accepted wireless=${value.wireless}")
                            })
                        }
                    }
                }
            }
            is ProjectionEffect.Teardown -> {
                if(::autoHandover.isInitialized)autoHandover.cancel()
                receiverWaitingAttempt=null; clearMetadata(); bluetoothTransport.close(); bluetoothTransport.cut(false)
                nativeStopObserved=false; nativeStopCompletion=null; nativeAutoCompletion=null
                autoWireless.stop(); video?.setSurface(null)
                autoWifiConfig=null; autoNetwork=null
                main.post { releaseFocus() }
                var hotspotDone=false; var nativeDone=false; var autoDone=false; var clean=true; var hotspotStopping=false
                fun complete() { if(hotspotDone && nativeDone && autoDone) {
                    if(clean)firmware.reset()
                    coordinator.accept(ProjectionEvent.Stopped(value.attempt,clean))
                } }
                fun stopHotspot() {
                    if(!nativeDone || !autoDone || hotspotStopping)return
                    hotspotStopping=true
                    wireless.stop(value.keepWifiDisabled) { ok -> clean=clean && ok; hotspotDone=true; complete() }
                }
                androidAuto.stop { ok -> clean=clean && ok; autoDone=true; stopHotspot() }
                val receiver=client
                nativeIo.execute {
                    // This lane also drains an in-flight bind before issuing the native stop.
                    dispatch {
                        val bound=client ?: receiver
                        if(bound==null) { nativeDone=true; stopHotspot(); complete() }
                        else nativeIo.execute {
                            val stopResult=runCatching { check(bound.command(201,0)>=0); bound.state()==0 }
                            dispatch {
                                if(snapshot.attempt==value.attempt && snapshot.phase==ProjectionPhase.STOPPING) {
                                    fun stopped(ok:Boolean) {
                                        clean=clean && ok; nativeDone=true
                                        if(!ok) {
                                            receiverLife.accept(ReceiverLivenessEvent.Died(receiverLife.epoch))
                                        }
                                        stopHotspot(); complete()
                                    }
                                    if(stopResult.isFailure)stopped(false)
                                    else if(stopResult.getOrDefault(false) || nativeStopObserved)stopped(true)
                                    else nativeStopCompletion=::stopped
                                }
                            }
                        }
                    }
                }
            }
            ProjectionEffect.Restore -> {
                if(snapshot.phase==ProjectionPhase.FAILED && snapshot.failure?.phase==ProjectionPhase.STOPPING) {
                    nativeStopCompletion=null
                    if(client!=null)nativeIo.execute { NativeProjectionStartup.request() }
                    wireless.stop(false) { }
                }
                wireless.restore(); main.post { releaseFocus(); MediaRepository.get(this).restoreProjectionRouting() }; if(destroying)finishShutdown() }
        }
    }
    private fun focus(stream:Int,gain:Int):AudioFocusRequest {
        val generation=snapshot.attempt
        lateinit var request:AudioFocusRequest
        request=AudioFocusRequest.Builder(gain)
            .setAudioAttributes(AudioAttributes.Builder().setLegacyStreamType(stream).build())
            .setOnAudioFocusChangeListener({ change ->
                event("audio focus change attempt=$generation stream=$stream change=$change")
                if(stream==AudioManager.STREAM_MUSIC && change==AudioManager.AUDIOFOCUS_LOSS && mediaFocus===request) dispatch {
                    if(current(generation) && mediaFocus===request && snapshot.connected && MediaRepository.get(this).policy.selected==AudioSource.CARPLAY) {
                        val receiver=client
                        if(receiver!=null)nativeTask(generation) { receiver.command(216,0) }
                    }
                }
            },main).build()
        return request
    }
    private fun syncAudioFocus(value:ProjectionAudioSnapshot) {
        val plan=ProjectionFocusPlan.from(value,snapshot.connected,snapshot.transport.auto,mediaFocus!=null)
        if(plan!=observedFocusPlan) {
            observedFocusPlan=plan
            event("audio focus plan attempt=${snapshot.attempt} music=${plan.music} auxiliary=${plan.auxiliary} guidance=${plan.guidance} speech=${plan.speech}")
        }
        fun request(wanted:Boolean,current:AudioFocusRequest?,stream:Int,gain:Int):AudioFocusRequest? {
            if(!wanted) {
                current?.let { manager.abandonAudioFocusRequest(it); event("audio focus release attempt=${snapshot.attempt} stream=$stream") }
                return null
            }
            if(current!=null)return current
            val next=focus(stream,gain)
            val result=manager.requestAudioFocus(next)
            event("audio focus request attempt=${snapshot.attempt} stream=$stream gain=$gain result=$result")
            return if(result==AudioManager.AUDIOFOCUS_REQUEST_GRANTED)next else null
        }
        if(!plan.speech)voiceFocus=request(false,voiceFocus,AudioManager.STREAM_VOICE_CALL,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        mediaFocus=request(plan.music,mediaFocus,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN)
        auxiliaryFocus=request(plan.auxiliary,auxiliaryFocus,AudioManager.STREAM_SYSTEM,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        navigationFocus=request(plan.guidance,navigationFocus,AudioManager.STREAM_SYSTEM,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        if(plan.speech)voiceFocus=request(true,voiceFocus,AudioManager.STREAM_VOICE_CALL,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        if(plan.guidance) {
            val headunit=HeadunitRepository.get(this)
            if(headunit.sound.values[14]==0)headunit.audio(9,1)
        }
    }
    private fun hardwareKey(key:Int,fromUi:Boolean=false) {
        if(!snapshot.connected)return
        val repository=MediaRepository.get(this)
        val interrupt=key in setOf(4099,4100,4101,4108,4109,4110,4111)
        if(!fromUi && !interrupt && repository.policy.selected!=AudioSource.CARPLAY)return
        if(snapshot.transport.auto) {
            val androidKey=when(key) { 4097,4110->87;4098,4108->88;4099->5;4100->6;4101->84;4102->126;4103->127;4104->85;4105->19;4106->20;4107->23;4109->87;4111->88;4112->3;else->return }
            androidAuto.key(androidKey); return
        }
        val action=ProjectionHardwareKeys.action(key,repository.policy.calling,audio.snapshot.voiceFocus,output!=null) ?: return
        val receiver=client ?: return
        // A rejected key is logged; it does not end the session.
        fun send() { if(snapshot.connected && client===receiver)receiverTask(receiver,{ action.commands.forEach { check(receiver.command(it.code,*it.values.toIntArray())>=0) } }) }
        if(action.showProjection) {
            main.post { startActivity(Intent(this,MainActivity::class.java).putExtra("openProjection",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            val generation=snapshot.attempt
            worker.schedule({ if(snapshot.attempt==generation)send() },800,TimeUnit.MILLISECONDS)
        } else send()
    }
    private fun releaseFocus() {
        mediaFocus?.let(manager::abandonAudioFocusRequest); mediaFocus=null
        auxiliaryFocus?.let(manager::abandonAudioFocusRequest); auxiliaryFocus=null
        navigationFocus?.let(manager::abandonAudioFocusRequest); navigationFocus=null
        voiceFocus?.let(manager::abandonAudioFocusRequest); voiceFocus=null
        audio.reset(); MediaRepository.get(this).projectionCall(false)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        val startup=firstStart; firstStart=false
        if(intent?.getBooleanExtra("resumePhone",false)==true) {
            readInputs()
            dispatch { if(!startup || snapshot.phase in setOf(ProjectionPhase.IDLE,ProjectionPhase.FAILED))coordinator.accept(ProjectionEvent.Retry) }
        }
        if(intent?.getBooleanExtra("launchHomeAtBoot",false)==true && !homeLaunchScheduled) {
            homeLaunchScheduled=true
            // FYT explicitly opens its factory launcher during startup even when HOME is Crown.
            // One boot handoff after that startup; never fight later navigation or another HOME choice.
            main.postDelayed({
                val home=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                if(packageManager.resolveActivity(home,PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName==packageName) {
                    Log.i("CrownBoot","Opening selected Crown Home after FYT startup")
                    runCatching { startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { event("Cannot open Home at boot (${it.javaClass.simpleName})") }
                }
            },8000)
        }
        return START_STICKY
    }
    override fun onBind(intent:Intent?)=null
    override fun onDestroy() {
        retiring=this; instance=null; availability.toList().forEach { it(null) }
        MediaRepository.get(this).unobserve(repositoryObserver); HeadunitRepository.get(this).unobserve(illuminationObserver)
        runCatching { unregisterReceiver(usb) }
        statusObservers.clear(); main.removeCallbacksAndMessages(null)
        metadataObservers.clear(); controls.close()
        dispatch {
            destroying=true
            receiverLife.accept(ReceiverLivenessEvent.Stop)
            coordinator.accept(ProjectionEvent.Stop)
        }
        super.onDestroy()
    }
    private fun finishShutdown() {
        if(finishing)return
        finishing=true
        touchLane.close(); autoHandover.cancel();autoWireless.close(); androidAuto.close(); video?.close(); client?.close(); bluetoothTransport.shutdown()
        main.post { releaseFocus(); audio.close() }
        // Keep restoration broadcasts/one-shot work alive until the in-flight STA switch settles.
        worker.schedule({
            wireless.close(); firmware.close(); alive=false
            timers.values.forEach { it.cancel(false) }; timers.clear()
            val clean=snapshot.failure?.phase!=ProjectionPhase.STOPPING
            released.complete(clean)
            if(clean && retiring===this)retiring=null
            ProjectionDiagnostics.close()
            worker.shutdown()
        },6,TimeUnit.SECONDS)
    }
    companion object {
        var instance:ProjectionService?=null; private set
        private val receiverExecutor=Executors.newSingleThreadExecutor()
        private val cooldowns=ProjectionTiming()
        @Volatile private var retiring:ProjectionService?=null
        private val availability=mutableSetOf<(ProjectionService?)->Unit>()
        fun observeAvailability(observer:(ProjectionService?)->Unit) { availability.add(observer); observer(instance) }
        fun unobserveAvailability(observer:(ProjectionService?)->Unit) { availability.remove(observer) }
        fun stockDisabled(context:Context)=runCatching { context.packageManager.getApplicationEnabledSetting("com.syu.carlink")==PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER }.getOrDefault(false)
        fun start(context:Context,boot:Boolean=false,resume:Boolean=false) { context.startForegroundService(Intent(context,ProjectionService::class.java).putExtra("launchHomeAtBoot",boot).putExtra("resumePhone",resume)) }
    }
}
