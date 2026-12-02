package dev.crown.headunit.projection

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
import java.nio.ByteBuffer
import java.lang.reflect.Array as ReflectArray
import java.util.function.BiConsumer

/** One GAL session. All lifecycle operations run on the projection worker, not Binder callbacks. */
class AndroidAutoSession(private val context:Context,private val runtime:OemAutoRuntime,
    private val dispatch:(()->Unit)->Unit,private val event:(String)->Unit,
    private val state:(Int)->Unit,private val audio:(String,Boolean)->Unit,
    private val nowPlaying:(ProjectionNowPlayingUpdate)->Unit={},
    private val returnHome:()->Unit={},private val progress:(String)->Unit={},
    private val phoneNotice:(String?)->Unit={},
    private val deviceRequest:(String,Any?)->Unit={ _,_-> },
    private val deviceState:()->dev.crown.headunit.media.BluetoothState={ dev.crown.headunit.media.MediaRepository.get(context).bluetooth },
    private val deviceInventory:((dev.crown.headunit.media.BluetoothState)->AutoDeviceInventory)?=null,
    private val switchPhone:(AutoDevice,(AutoSwitchStatus)->Unit)->Unit={ _,done -> done(AutoSwitchStatus.INTERNAL_ERROR) },
    private val switchReply:(AutoSwitchRequest,AutoSwitchStatus,(AutoSwitchStatus)->Unit)->Unit={ _,status,reply -> reply(status) },
    private val videoFailed:((String)->Unit)?=null,private val disconnected:()->Unit):AutoCloseable {
    private val main=Handler(Looper.getMainLooper())
    private val protocol="com.google.android.projection.protocol."
    private val sink="com.google.android.projection.sink."
    private var gal:Any?=null
    private var transport:Any?=null
    private var focus:Any?=null
    private var navigationFocus:Any?=null
    private var navigationListener:Any?=null
    @Volatile private var navigationUsesNative=true
    @Volatile private var callActive=false
    private val audioStreams=java.util.concurrent.atomic.AtomicReference(AutoAudioStreams())
    private var pairingAddress:String?=null
    private val peer=AutoSessionPeer()
    val phoneAddress get()=peer.address
    private var microphone:Any?=null
    private val players=mutableListOf<Any>()
    private val readiness=AutoVideoReadiness({ state(4); event("Android Auto streaming session ready") },progress)
    private val decoder=AutoVideoDecoder(event,{ message -> post { failVideo(message) } },{ post { readiness.rendered() } })
    private fun failVideo(message:String) { videoFailed?.invoke(message) ?: disconnected() }
    @Volatile private var closing=false
    @Volatile private var started=false
    @Volatile var ownershipReleased=false;private set
    private var prepared=false
    private var receiverLease:Any?=null
    @Volatile private var audioEnabled:Boolean?=null
    private var nightMode:Boolean?=null
    private var gpsFeed:AutoGpsFeed?=null
    private var visible=false
    private val artworkFiles=mutableListOf<java.io.File>()
    private var frameworkBonds=AutoBondRoster()
    private var lastDeviceReply:AutoSwitchStatus?=null
    private val bondTimer=Handler(Looper.getMainLooper())
    private val bondIo=java.util.concurrent.Executors.newSingleThreadExecutor {job -> Thread(job,"CrownAutoBonds").apply {isDaemon=true}}
    private val bondRefresh=AutoBondRefresh({job -> bondIo.execute {job()} },::post,
        {delay,job -> bondTimer.postDelayed({post(job)},delay)}, {bondTimer.removeCallbacksAndMessages(null)},
        {FrameworkBondInventory.read(context.applicationContext)}, {roster -> frameworkBonds=roster;deviceRequests.list()})
    private val deviceRequests=AutoDeviceRequests({val state=deviceState();deviceInventory?.invoke(state) ?: AutoDeviceInventory.reconcile(state,frameworkBonds)},{ started && !closing },
        { dev.crown.headunit.media.MediaRepository.get(context).policy.calling },::post,
        { list -> gal?.let { g ->
            val devices=list.devices.map { runtime.new(protocol+"GalReceiver\$ConnectedDevice",it.name,it.id) }
            runtime.call(runtime.field(g,"galReceiver"),"sendCarConnectedDevices",devices,false,list.final)
        } },{ request,status ->
            var submitted:AutoSwitchStatus?=null
            switchReply(request,status) { result -> gal?.let { g ->
                runtime.call(runtime.field(g,"galReceiver"),"sendUserSwitchResponse",result.code,request.original);submitted=result
            } }
            lastDeviceReply=submitted
        },switchPhone,{message ->
            val result=lastDeviceReply;lastDeviceReply=null
            phoneNotice(if(message==null && result!=null && result!=AutoSwitchStatus.OK)
                "Phone switch could not complete; choose the phone in Crown" else message)
        })
    private fun handleDeviceRequest(kind:String,device:Any?) {
        deviceRequest.invoke(kind,device)
        when(kind) {
            "devices"->if(!started || deviceInventory!=null || !bondRefresh.refresh())deviceRequests.list()
            "switch"->if(device!=null) {
                val request=runCatching { AutoSwitchRequest(runtime.field(device,"deviceId") as Int,runtime.field(device,"deviceName") as String,device) }.getOrNull()
                if(request!=null && request.name.length<=512)deviceRequests.request(request) else phoneNotice("Invalid phone-switch request")
            }
        }
    }
    private fun post(action:()->Unit) { if(!closing) dispatch { if(!closing) runCatching(action).onFailure { event("Android Auto: ${it.cause?.message ?: it.message}"); disconnected() } } }
    /** For touches, keys, metadata, night mode and device lists: a failure is logged and the session keeps running. */
    private fun postBestEffort(action:()->Unit) { if(!closing) dispatch { if(!closing) runCatching(action).onFailure { event("Android Auto action failed (${receiverRootCause(it).javaClass.simpleName})") } } }
    fun prepare(surfaceView:SurfaceView,bluetoothAddress:String,wifi:AutoWifiNetwork?=null) {
        check(gal==null && !closing && receiverLease==null)
        receiverLease=runtime.acquireReceiver()
        val r=runtime
        val g=r.new(sink+"GalIntegration"); gal=g
        val gps=AutoGpsFeed(context,dispatch,{ fix ->
            if(!closing)runCatching { r.call(r.field(g,"sensors"),"reportLocation",fix) }
                .onFailure { event("Android Auto GPS delivery unavailable (${receiverRootCause(it).javaClass.simpleName})") }
        },{ batch ->
            if(!closing)runCatching { r.call(r.field(g,"sensors"),"reportGpsSatelliteData",batch.usedCount,true,batch.count,batch.prns,batch.snrs,batch.used,batch.azimuths,batch.elevations) }
                .onFailure { event("Android Auto satellite delivery unavailable (${receiverRootCause(it).javaClass.simpleName})") }
        },{ if(!closing)event("Headunit GPS feedback unavailable; check location permission and GPS settings") })
        gpsFeed=gps
        val media=dev.crown.headunit.media.MediaRepository.get(context)
        focus=r.new("dev.crown.auto.FocusManager",g,java.util.function.BooleanSupplier { media.policy.calling })
        navigationFocus=r.new(sink+"navigation.NavigationFocusManager",g)
        navigationListener=r.proxy(sink+"navigation.NavigationFocusManager\$NavigationFocusListener") { _,args ->
            if(!closing)navigationUsesNative=args.firstOrNull()==true
            null
        }
        r.call(navigationFocus!!,"registerListener",navigationListener)
        val mic=r.new(sink+"audio.MicrophoneRecorder"); microphone=mic
        listOf(intArrayOf(3,48000,12),intArrayOf(0,16000,4),intArrayOf(5,16000,4)).forEach {
            val player=r.new(sink+"audio.AudioPlayer",it[0],it[1],it[2],2,null)
            players.add(player); r.call(player,"registerAudioFocusManager",focus); r.call(focus!!,"registerFocusChangeListener",player)
        }
        val audioListeners=ReflectArray.newInstance(r.type(protocol+"AudioSink\$AudioListener"),3)
        players.forEachIndexed { i,player ->
            val listener=r.proxy(protocol+"AudioSink\$AudioListener") { name,args ->
                if(closing && name !in setOf("onStop","onShutdown"))return@proxy null
                val kind=if(i==0)"media" else if(i==1)"navigation" else "voice$i"
                if(name=="onStart") { audioStreams.updateAndGet { it.update(kind,true) };publishAudio() }
                if(name=="onStop" || name=="onShutdown") { audioStreams.updateAndGet { it.update(kind,false) };publishAudio() }
                r.call(player,name,*args)
            }
            ReflectArray.set(audioListeners,i,listener)
        }
        val micListener=r.proxy(protocol+"AudioSource\$AudioSourceListener") { name,args ->
            if(closing) {
                if(name=="microphoneRequestCallback")-1 else null
            } else if(name=="microphoneRequestCallback" && args.firstOrNull()==true && media.policy.calling) {
                -1
            } else if(name=="microphoneRequestCallback" && args[0]==true && context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
                event("Microphone permission is needed for Android Auto voice input"); -1
            } else r.call(mic,name,*args)
        }
        val app=r.proxy(protocol+"GalReceiver\$AppMessageListener") { name,args ->
            when(name) {
                "onDisconnected", "onUnrecoverableError" -> post { event("Android Auto disconnected"); disconnected() }
                "onVoiceSessionNotification" -> { audioStreams.updateAndGet { it.update("assistant",args.firstOrNull()==1) };publishAudio() }
                "onNavigationFocusRequest" -> post { navigationRequest(args.firstOrNull() as? Int) }
            }; null
        }
        val audioFocus=r.proxy(protocol+"GalReceiver\$AudioFocusListener") { _,args ->
            post {
                if(audioEnabled==false && args[0]==r.constant(protocol+"GalReceiver","AUDIO_FOCUS_GAIN"))guidanceFocus(false)
                else r.call(focus!!,"handleAudioFocusRequest",args[0])
                publishAudio()
            }; null
        }
        val icons=r.proxy(protocol+"GalReceiver\$ProjectedModeIconReceiver") { _,_ -> null }
        val bye=r.proxy(protocol+"GalReceiver\$ByeByeHandler") { name,_ ->
            post { if(name=="onByeByeRequest")r.call(r.field(g,"galReceiver"),"sendByeByeResponse"); disconnected() }; null
        }
        val user=BiConsumer<String,Any?> { kind,device -> postBestEffort { handleDeviceRequest(kind,device) } }
        val bt=r.proxy(protocol+"BluetoothEndpoint\$BluetoothEventListener") { name,args ->
            if(name=="onPairingRequest")post {
                val requested=args.firstOrNull() as? String
                val identified=peer.report(requested)
                val linked=identified && !media.policy.calling && AutoPairingReadiness.ready(media.bluetooth,peer.address)
                pairingAddress=if(linked)null else peer.address
                r.call(r.field(g,"bluetooth"),"onReadyForPairing",linked)
                phoneNotice(if(linked)null else if(media.policy.calling)"Finish the call before pairing this Android phone for Bluetooth calls." else AutoPairingReadiness.SETUP)
            }; null
        }
        val video=r.new("dev.crown.auto.VideoListener",BiConsumer<String,Array<Any?>> { name,args ->
            if(!closing) runCatching { when(name) {
                "config" -> decoder.configuration(args[0] as ByteArray)
                "size" -> post {
                    val w=args[0] as Int; val h=args[1] as Int
                    check(w==1280 && h==720) { "Unexpected Android Auto viewport ${w}x$h" }
                    check(r.call(args[2]!!,"getHeightMargin")==88 && r.call(args[2]!!,"getWidthMargin")==0) { "Android Auto did not select the climate viewport" }
                    decoder.size(w,h); progress("auto-transport-connected"); readiness.negotiated()
                    event("Android Auto negotiated 1280×632 viewport in 1280×720 video; awaiting frames")
                }
                "frame" -> {
                    val frame=args[0]!!; val session=r.field(frame,"sessionId") as Int
                    val ack={ post { r.call(r.field(g,"mainDisplayVideoSink"),"ackFrames",session,1) } }
                    val bytes:ByteArray; val timestamp:Long
                    try {
                        val buffer=(r.field(frame,"data") as ByteBuffer).duplicate()
                        check(buffer.remaining() in 1..2097152) { "Invalid video frame size" }
                        bytes=ByteArray(buffer.remaining()); buffer.get(bytes)
                        timestamp=r.field(frame,"timestamp") as Long
                    } catch(failure:Exception) { ack(); throw failure }
                    decoder.frame(bytes,timestamp,ack)
                    postBestEffort { readiness.frame() }
                }
                "focusRequest" -> post {
                    val projected=args[0]==r.constant(protocol+"VideoSink","VIDEO_FOCUS_PROJECTED")
                    setVisible(projected)
                    if(args[0]==r.constant(protocol+"VideoSink","VIDEO_FOCUS_NATIVE"))main.post { if(!closing)returnHome() }
                }
            } }.onFailure { failure -> post { failVideo("Android Auto video callback failed (${receiverRootCause(failure).javaClass.simpleName})") } }
        })
        val driverSide=dev.crown.headunit.headunit.HeadunitRepository.get(context).driverSide?.takeIf { it in 0..1 }
            ?: error("Waiting for the headunit driver-side setting")
        val car=AndroidAutoIdentity.carInfo(r,AndroidAutoIdentity.read(context),driverSide)
        val mediaEnum=protocol.replace("protocol.","proto.")+"Protos\$MediaPlaybackStatus\$State"
        fun mediaNumber(name:String)=r.call(r.enum(mediaEnum,name),"getNumber") as Int
        val playing=mediaNumber("PLAYING"); val paused=mediaNumber("PAUSED"); val stopped=mediaNumber("STOPPED")
        val cluster=r.new("dev.crown.auto.MediaListener",BiConsumer<String,Array<Any?>> { kind,args -> postBestEffort {
            when(kind) {
                "metadata" -> {
                    val artwork=args[3] as? ByteArray
                    val path=if(artwork!=null && artwork.isNotEmpty())runCatching {
                        java.io.File.createTempFile("auto-cover-",".img",context.cacheDir).also { file ->
                            file.writeBytes(artwork); artworkFiles.add(file)
                            while(artworkFiles.size>2)artworkFiles.removeAt(0).delete()
                        }.absolutePath
                    }.getOrDefault("") else ""
                    nowPlaying(ProjectionNowPlayingUpdate(title=(args[0] as? String).orEmpty(),album=(args[1] as? String).orEmpty(),
                        artist=(args[2] as? String).orEmpty(),artworkPath=path,durationMs=AndroidAutoMetadata.milliseconds(args[4] as Int)))
                }
                "status" -> nowPlaying(AndroidAutoMetadata.status(args[0] as Int,playing,paused,stopped,args[1] as Int,
                    args[2] as Boolean,args[3] as Boolean,args[4] as Boolean))
            }
        } })
        val credentials=r.credentials
        val wifiProvider=wifi?.let { network ->
            val builder=r.new(protocol+"CarWifi\$CarWifiCredentials\$Builder")
            r.call(builder,"setWifiSsid",network.ssid); r.call(builder,"setWifiPassword",network.password)
            r.call(builder,"setWifiSecurityMode",r.enum("com.google.android.projection.proto.Protos\$WifiSecurityMode","WPA2_PERSONAL"))
            r.call(builder,"setAccessPointType",r.enum("com.google.android.projection.proto.Protos\$AccessPointType","DYNAMIC"))
            r.call(builder,"addSupportedWifiChannels",intArrayOf(if(network.channel>0)network.channel else 0))
            val config=r.call(builder,"build")!!
            r.new("dev.crown.auto.WifiProvider",java.util.function.Supplier<Any> { config })
        }
        AutoReceiverBootstrap.initialize(r,g,AutoReceiverBootstrap.Configuration(surfaceView,main,car,credentials,
            app,audioFocus,icons,bye,user,video,audioListeners,micListener,bt,cluster,requireNotNull(focus),gps.supportedSensors(),bluetoothAddress,wifiProvider,wifi?.bssid))
        val builder=r.call(r.type("com.google.android.projection.proto.Protos\$VideoConfiguration"),"newBuilder")!!
        r.call(builder,"setCodecResolution",r.enum("com.google.android.projection.proto.Protos\$VideoCodecResolutionType","VIDEO_1280x720"))
        r.call(builder,"setFrameRate",r.enum("com.google.android.projection.proto.Protos\$VideoFrameRateType","VIDEO_FPS_30"))
        r.call(builder,"setWidthMargin",0); r.call(builder,"setHeightMargin",AndroidAutoDisplay().heightMargin)
        r.call(builder,"setDensity",160); r.call(builder,"setRealDensity",144); r.call(builder,"setDecoderAdditionalDepth",3)
        val videoSink=r.field(g,"mainDisplayVideoSink")
        r.call(videoSink,"addSupportedConfiguration",r.call(builder,"build"))
        r.call(videoSink,"setCodecType",r.enum("com.google.android.projection.proto.Protos\$MediaCodecType","MEDIA_CODEC_VIDEO_H264_BP"))
        val audioSinks=r.field(g,"audioSinks")
        listOf("AUDIO_STREAM_MEDIA","AUDIO_STREAM_GUIDANCE","AUDIO_STREAM_SYSTEM_AUDIO").forEachIndexed { i,type ->
            val channel=ReflectArray.get(audioSinks,i)
            r.call(channel,"addSupportedConfiguration",if(i==0)48000 else 16000,16,if(i==0)2 else 1)
            r.call(channel,"setAudioType",r.enum("com.google.android.projection.proto.Protos\$AudioStreamType",type))
            r.call(channel,"setCodecType",r.enum("com.google.android.projection.proto.Protos\$MediaCodecType","MEDIA_CODEC_AUDIO_PCM"))
            r.call(players[i],"registerAudioSink",channel)
        }
        val input=r.field(g,"mainDisplayInputSource")
        r.call(input,"registerKeyCodes",intArrayOf(19,20,21,22,23,84,4,3,126,127,85,88,87,5,6))
        r.call(input,"registerTouchScreen",1280,720,r.constant(protocol+"InputSource","TOUCHSCREEN_TYPE_CAPACITIVE"))
        val source=r.field(g,"audioSource")
        r.call(source,"setConfig",r.call(mic,"getSamplingRate"),r.call(mic,"getNumberOfBits"),r.call(mic,"getNumberOfChannels"))
        r.call(mic,"setGalAudioSource",source)
        prepared=true;event("Android Auto receiver configured with headunit driver side and persistent climate controls")
    }
    fun start(device:UsbDevice,mayPlay:Boolean) {
        startTransport(runtime.new("com.google.android.projection.transport.usb.UsbHostTransport",context.getSystemService(UsbManager::class.java),device),mayPlay)
    }
    fun startTransport(connection:Any,mayPlay:Boolean=true) {
        check(!started && !closing && gal!=null)
        transport=runtime.new("dev.crown.auto.ObservedTransport",connection)
        audioEnabled=mayPlay
        runtime.call(focus!!,"setMediaEnabled",mayPlay)
        callActive=dev.crown.headunit.media.MediaRepository.get(context).policy.calling
        runtime.call(focus!!,"setCarCall",callActive)
        if(callActive)runtime.call(focus!!,"handleAudioFocusRequest",runtime.constant(protocol+"GalReceiver","AUDIO_FOCUS_RELEASE"))
        else { runtime.call(focus!!,"enablePhoneFocus");if(!mayPlay)guidanceFocus(true) }
        started=true; state(2); progress("auto-transport-started"); runtime.call(gal!!,"start",transport); gpsFeed?.start(); setVisible(visible)
    }
    fun surface(value:Surface?) {
        visible=value?.isValid==true; readiness.surface(visible); decoder.surface(value)
        if(started)post { setVisible(visible) }
    }
    fun touch(motion:MotionEvent) { val copy=MotionEvent.obtain(motion); postBestEffort { try { gal?.let { runtime.call(runtime.field(it,"mainDisplayInputSource"),"sendTouchEvent",copy) } } finally { copy.recycle() } } }
    fun key(code:Int) { if(started)postBestEffort {
        gal?.let { receiver ->
            val input=runtime.field(receiver,"mainDisplayInputSource")
            val down=runtime.call(input,"sendKeyEvent",KeyEvent(KeyEvent.ACTION_DOWN,code))
            val up=runtime.call(input,"sendKeyEvent",KeyEvent(KeyEvent.ACTION_UP,code))
            if(down!=true || up!=true)event("Android Auto rejected the key event")
        }
    } }
    private fun navigationRequest(value:Int?) {
        val manager=navigationFocus ?: return
        val native=runtime.constant(protocol+"GalReceiver","NAVIGATION_FOCUS_STATE_NATIVE") as Int
        val projected=runtime.constant(protocol+"GalReceiver","NAVIGATION_FOCUS_STATE_PROJECTED") as Int
        if(value==native || value==projected)runtime.call(manager,"handleNavigationFocusRequest",value)
        else { runtime.call(manager,"enforceNavigationFocus",navigationUsesNative);event("Android Auto navigation focus request unsupported") }
    }
    fun calling(active:Boolean) { post {
        val media=dev.crown.headunit.media.MediaRepository.get(context)
        val busy=active || media.policy.calling
        val changed=callActive!=busy;callActive=busy
        if(prepared) {
            val focusChanged=runtime.call(focus!!,"setCarCall",busy)==true
            if(changed || focusChanged) {
                if(busy)pauseMicrophone()
                if(!busy) { if(audioEnabled==false)guidanceFocus(true) else runtime.call(focus!!,"enablePhoneFocus") }
                publishAudio()
            }
        }
        pairingAddress?.let { if(!media.policy.calling && AutoPairingReadiness.ready(media.bluetooth,it)) {
            pairingAddress=null;phoneNotice(null)
        } }
    } }
    private fun pauseMicrophone() {
        runCatching {
            microphone?.let { recorder ->
                val thread=recorder.javaClass.getDeclaredField("mAudioThread").apply { isAccessible=true }.get(recorder)
                if(thread!=null)runtime.call(thread,"onPause")
            }
        }.onFailure { event("Android Auto microphone pause unavailable (${receiverRootCause(it).javaClass.simpleName})") }
    }
    private fun publishAudio() {
        main.post {
            if(closing)return@post
            val manager=focus ?: return@post
            val blocked=callActive || dev.crown.headunit.media.MediaRepository.get(context).policy.calling
            val plan=audioStreams.get().routed(
                audioEnabled!=false && runtime.call(manager,"canPhonePlay",3)==true,
                runtime.call(manager,"canPhonePlay",0)==true,runtime.call(manager,"canPhonePlay",5)==true,blocked)
            audio("media",plan.media);audio("navigation",plan.navigation);audio("voice2",plan.system);audio("assistant",plan.assistant)
        }
    }
    private fun guidanceFocus(unsolicited:Boolean) {
        val receiver=gal ?: return
        val manager=focus ?: return
        runtime.call(manager,"handleAudioFocusRequest",runtime.constant(protocol+"GalReceiver","AUDIO_FOCUS_GAIN_TRANSIENT_MAY_DUCK"))
        val state=if(runtime.call(manager,"canPhonePlay",0)==true)"AUDIO_FOCUS_STATE_GAIN_TRANSIENT_GUIDANCE_ONLY" else "AUDIO_FOCUS_STATE_LOSS"
        runtime.call(runtime.field(receiver,"galReceiver"),"setAudioFocus",runtime.constant(protocol+"GalReceiver",state),unsolicited)
        publishAudio()
    }
    fun setAudioEnabled(enabled:Boolean) { if(started && enabled!=audioEnabled)post {
        audioEnabled=enabled; focus?.let {
            runtime.call(it,"setMediaEnabled",enabled)
            if(enabled && !callActive)runtime.call(it,"enablePhoneFocus") else if(!callActive) {
                guidanceFocus(true)
                // The stock player consults our channel-specific gate and stops only stream 3.
                players.firstOrNull()?.let { player -> runtime.call(player,"onPhoneFocusChange",
                    runtime.constant(protocol+"GalReceiver","AUDIO_FOCUS_STATE_GAIN_TRANSIENT_GUIDANCE_ONLY"),true) }
            }
            publishAudio()
        }
    } }
    fun night(enabled:Boolean) { if(started && enabled!=nightMode)postBestEffort {
        nightMode=enabled; gal?.let { runtime.call(runtime.field(it,"sensors"),"reportNightModeData",enabled) }
    } }
    private fun setVisible(visible:Boolean) {
        gal?.let { runtime.call(runtime.field(it,"mainDisplayVideoSink"),"setVideoFocus",runtime.constant(protocol+"VideoSink",if(visible)"VIDEO_FOCUS_PROJECTED" else "VIDEO_FOCUS_NATIVE"),-1,true) }
    }
    override fun close() { close {} }
    fun close(retired:(Boolean)->Unit) = retire("HU_BYEBYE",retired)
    /** Owner-only handoff primitive. A failed response leaves the current session alive.
     * The transfer coordinator must establish readiness before supplying a success response. */
    fun closeAfterResponse(response:()->Unit,retired:(Boolean)->Unit):Boolean {
        if(closing || !started || gal==null)return false
        if(runCatching(response).isFailure)return false
        retire("MD_BYEBYE",retired)
        return true
    }
    private fun retire(stopReason:String,retired:(Boolean)->Unit) {
        if(closing) { retired(false); return }
        closing=true; gpsFeed?.close(); gpsFeed=null; decoder.close(); artworkFiles.forEach { it.delete() }; artworkFiles.clear()
        deviceRequests.retire()
        peer.retire()
        bondRefresh.close();bondIo.shutdownNow()
        runCatching { gal?.let { runtime.call(runtime.field(it,"galReceiver"),"retireUserCallbacks") } }
        navigationListener?.let { listener -> runCatching { navigationFocus?.let { runtime.call(it,"unregisterListener",listener) } } }; navigationListener=null
        runCatching { navigationFocus?.let { runtime.call(it,"enforceNavigationFocus",true) } }; navigationFocus=null;navigationUsesNative=true
        runCatching { microphone?.let { runtime.call(it,"stop") } }
        val stopAccepted=runCatching { if(started)gal?.let { runtime.call(it,"stop",runtime.enum(protocol+"Transport\$StopReason",stopReason)) } }.isSuccess
        // The OEM watchdog may notify disconnection with live I/O threads. Verify
        // their terminal states and actual latch completion before native destruction.
        val retiringGal=gal;val retiringTransport=transport;gal=null
        Thread({
            val idle=retiringGal==null || AutoIoRetirement({runtime.ioSnapshot(runtime.field(retiringGal,"galReceiver"))},
                android.os.SystemClock::elapsedRealtime,Thread::sleep).await(started)
            val flushed=stopReason!="MD_BYEBYE" || runCatching {
                retiringTransport!=null && runtime.call(retiringTransport,"stoppedBecause")=="MD_BYEBYE"
            }.getOrDefault(false)
            var clean=idle && runCatching { retiringGal?.let { runtime.call(it,"destroy") } }.isSuccess
            if(idle) {players.forEach { clean=runCatching { runtime.call(it,"tearDown") }.isSuccess && clean }; players.clear()}
            ownershipReleased=clean
            receiverLease?.let {runtime.releaseReceiver(it,clean)}
            try { dispatch { retired(clean && stopAccepted && flushed) } } catch(_:java.util.concurrent.RejectedExecutionException) { /* Owner already retired. */ }
        },"ToyotaAutoRetire").start()
        state(0); main.post { audio("reset",false) }
    }
}
