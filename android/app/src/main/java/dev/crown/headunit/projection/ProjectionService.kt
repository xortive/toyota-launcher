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
import dev.crown.headunit.MainActivity
import dev.crown.headunit.R
import dev.crown.headunit.media.MediaRepository
import dev.crown.headunit.media.AudioSource
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Keeps the installed native engine and socket under one owner across launcher pages. */
class ProjectionService:Service() {
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadScheduledExecutor()
    private var client:NativeProjectionClient?=null
    @Volatile private var video:ProjectionVideoReceiver?=null
    private var listener:ProjectionListener?=null
    private lateinit var audio:FytProjectionAudio
    private lateinit var manager:AudioManager
    private var mediaFocus:AudioFocusRequest?=null
    private var voiceFocus:AudioFocusRequest?=null
    private var navigationFocus:AudioFocusRequest?=null
    private var owned=false
    private var configured=false
    private var lastStart=0L
    private var homeLaunchScheduled=false
    private lateinit var wireless:WirelessHotspot
    @Volatile private var wirelessReady=false
    private var bluetoothIdentity:String?=null
    @Volatile private var wirelessConfiguration:String?=null
    private var illumination:Int?=null
    @Volatile private var output:Surface?=null
    @Volatile private var alive=true
    var nativeState=0; private set
    private val observers=mutableSetOf<(String,Int)->Unit>()
    var status="Preparing phone connection"; private set
    private fun event(message:String) {
        Log.i("CrownProjection",message)
        main.post { if(alive) { status=message; observers.toList().forEach { it(status,nativeState) } } }
    }
    fun observe(observer:(String,Int)->Unit) { observers.add(observer); observer(status,nativeState) }
    fun unobserve(observer:(String,Int)->Unit) { observers.remove(observer) }
    fun attach(surface:Surface?) {
        if(!alive) return
        output=surface; video?.setSurface(surface)
        worker.execute { if(configured) runCatching { client?.command(210,if(surface==null) 2 else 3) }.onFailure { event("Video control: ${it.message}") } }
    }
    fun detach(surface:Surface) { if(output===surface) attach(null) }
    fun touch(x:Int,y:Int,down:Boolean) {
        if(!alive) return
        worker.execute { if(configured) runCatching { client?.command(202,x.coerceIn(0,1279),y.coerceIn(0,631),if(down) 1 else 0) }.onFailure { event("Touch: ${it.message}") } }
    }
    override fun onCreate() {
        super.onCreate(); instance=this
        val notifications=getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("projection","Phone connection",NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).putExtra("projection",true),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        startForeground(18,Notification.Builder(this,"projection").setSmallIcon(R.drawable.climate_smartphone).setContentTitle("Crown phone connection")
            .setContentText("Phone receiver is active").setContentIntent(open).setOngoing(true).build())
        wireless=WirelessHotspot(this,{ config ->
            val ssid=config.SSID ?: return@WirelessHotspot
            val password=config.preSharedKey ?: return@WirelessHotspot
            val channel=runCatching { config.javaClass.getField("apChannel").getInt(config) }.getOrDefault(0)
            val band=runCatching { config.javaClass.getField("apBand").getInt(config) }.getOrDefault(0).coerceIn(0,1)
            val identity="$ssid:$channel:$band"
            worker.execute {
                if(identity!=wirelessConfiguration && MediaRepository.get(this).mayStartProjection()) {
                    runCatching { check(client?.wirelessNetwork(channel,2,band,ssid,password)?.let { it>=0 }==true) }.onSuccess {
                        wirelessConfiguration=identity; wirelessReady=true; event("Wireless CarPlay Wi-Fi ready; connect your phone by Bluetooth")
                    }.onFailure { event("Wireless CarPlay network handoff failed") }
                }
            }
        },::event,{ wirelessReady=false; wirelessConfiguration=null })
        manager=getSystemService(AudioManager::class.java)
        audio=FytProjectionAudio(this,::event).also { it.start() }
        worker.scheduleWithFixedDelay({ if(alive) tick() },0,2,TimeUnit.SECONDS)
    }
    fun stopSession() {
        wireless.close(); wirelessReady=false; wirelessConfiguration=null
        main.post { releaseFocus() }
        worker.execute { runCatching { client?.command(201,0) }; lastStart=0 }
    }
    fun relinquishAudio() { main.post { releaseFocus() } }
    private fun tick() {
        try {
            check(stockDisabled(this)) { "Disable stock Car Link during setup to enable Crown phone connection" }
            val receiver=client ?: NativeProjectionClient().also { client=it }
            if(!owned) {
                listener=ProjectionListener({ code,message ->
                    if(!alive) return@ProjectionListener
                    event("Receiver $code: $message")
                    if(code==100) {
                        val state=message.substringAfter("state=").toIntOrNull() ?: 0
                        main.post { nativeState=state; if(state==0) releaseFocus(); if(state==4 && MediaRepository.get(this).projectionSelected()) media() }
                    }
                    if(code==107) main.post {
                        val repository=MediaRepository.get(this)
                        val active=(message.substringAfter("state=").toIntOrNull() ?: 0)>0
                        if(repository.policy.selected==AudioSource.CARPLAY || !active) { audio.call(active); repository.projectionCall(active) }
                    }
                    if(code==108) main.post { if(MediaRepository.get(this).projectionSelected()) voice(message=="state=1") }
                },{ bundle ->
                    if(!alive) return@ProjectionListener
                    val media=bundle.getInt("\$CarPlay.AudioState",-1)
                    if(media>=0) main.post {
                        if(!MediaRepository.get(this).projectionSelected()) return@post
                        when(media and 4095) { 1 -> media(); 2049 -> navigation(true); 2048 -> navigation(false) }
                    }
                })
                check(receiver.registerListener(listener!!)==1) { "Receiver listener registration failed" }
                owned=true
                // Reset any abandoned OEM session once, after the package is disabled.
                receiver.command(201,0)
            }
            val state=receiver.state(); main.post { nativeState=state }
            if(!configured && state==0) {
                val transport=ProjectionVideoReceiver(output,ProjectionViewport(),::event)
                video=transport; transport.start()
                try { receiver.configure(ProjectionViewport()); configured=true }
                catch(e:Exception) { transport.close(); video=null; throw e }
                receiver.command(210,if(output==null) 2 else 3)
                event("Connect your iPhone by USB or select CarPlay for wireless connection")
            }
            if(configured) {
                val lighting=dev.crown.headunit.headunit.HeadunitRepository.get(this).display[4]?.takeIf { it in 0..1 }
                if(lighting!=null && lighting!=illumination && receiver.command(223,lighting)>=0) illumination=lighting
                val repository=MediaRepository.get(this)
                val apple=getSystemService(UsbManager::class.java).deviceList.values.any { it.vendorId==0x05ac }
                if(repository.mayStartProjection()) {
                    val bt=repository.bluetooth
                    val local=bt.localAddress?.takeIf { bt.localName.isNotBlank() }?.let { "${bt.localName}:$it" }
                    if(local!=null && local!=bluetoothIdentity) {
                        if(receiver.bluetoothIdentity(bt.localName,bt.localAddress!!)>=0)bluetoothIdentity=local
                    }
                    if(state==0 && !apple)wireless.ensure()
                    if(state==0 && (apple || (wirelessReady && bt.linked)) && SystemClock.elapsedRealtime()-lastStart>10000) {
                        lastStart=SystemClock.elapsedRealtime(); event(if(apple) "Connecting CarPlay" else "Connecting wireless CarPlay")
                        receiver.command(200,if(apple)0 else 1)
                    }
                } else if(state==0 && repository.chosenMode()!=dev.crown.headunit.media.PhoneMode.CARPLAY) { wireless.close(); wirelessReady=false; wirelessConfiguration=null }
            }
        } catch(e:Exception) {
            event("Phone connection: ${e.message}")
            if(client!=null) runCatching { client?.state() }.onFailure {
                client=null; owned=false; configured=false; illumination=null; bluetoothIdentity=null; wirelessConfiguration=null; wirelessReady=false; wireless.close(); video?.close(); video=null
                main.post { nativeState=0; releaseFocus() }
            }
        }
    }
    private fun focus(usage:Int,gain:Int):AudioFocusRequest = AudioFocusRequest.Builder(gain)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setOnAudioFocusChangeListener({ change ->
            if(usage==AudioAttributes.USAGE_MEDIA && change==AudioManager.AUDIOFOCUS_LOSS) worker.execute { runCatching { client?.command(216,0) } }
        },main).build()
    private fun media() {
        if(!MediaRepository.get(this).projectionSelected()) return
        audio.selectMedia()
        if(mediaFocus==null) mediaFocus=focus(AudioAttributes.USAGE_MEDIA,AudioManager.AUDIOFOCUS_GAIN).also { manager.requestAudioFocus(it) }
    }
    private fun voice(active:Boolean) {
        audio.voice(active)
        if(active && voiceFocus==null) voiceFocus=focus(AudioAttributes.USAGE_VOICE_COMMUNICATION,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).also { manager.requestAudioFocus(it) }
        if(!active) { voiceFocus?.let(manager::abandonAudioFocusRequest); voiceFocus=null }
    }
    private fun navigation(active:Boolean) {
        if(active && navigationFocus==null) navigationFocus=focus(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).also { manager.requestAudioFocus(it) }
        if(!active) { navigationFocus?.let(manager::abandonAudioFocusRequest); navigationFocus=null }
    }
    private fun releaseFocus() {
        mediaFocus?.let(manager::abandonAudioFocusRequest); mediaFocus=null
        voice(false); navigation(false); audio.call(false); MediaRepository.get(this).projectionCall(false)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.getBooleanExtra("launchHomeAtBoot",false)==true && !homeLaunchScheduled) {
            homeLaunchScheduled=true
            // FYT explicitly opens its factory launcher during startup even when HOME is Crown.
            // One boot handoff after that startup; never fight later navigation or another HOME choice.
            main.postDelayed({
                val home=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                if(packageManager.resolveActivity(home,PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName==packageName) {
                    Log.i("CrownBoot","Opening selected Crown Home after FYT startup")
                    runCatching { startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { event("Cannot open Home at boot: ${it.message}") }
                }
            },8000)
        }
        return START_STICKY
    }
    override fun onBind(intent:Intent?)=null
    override fun onDestroy() {
        alive=false; instance=null; observers.clear(); main.removeCallbacksAndMessages(null)
        wireless.close(); video?.close(); releaseFocus(); audio.close()
        worker.execute { if(owned) runCatching { client?.command(201,0) } }; worker.shutdown()
        super.onDestroy()
    }
    companion object {
        var instance:ProjectionService?=null; private set
        fun stockDisabled(context:Context)=runCatching { context.packageManager.getApplicationEnabledSetting("com.syu.carlink")==PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER }.getOrDefault(false)
        fun start(context:Context,boot:Boolean=false) { context.startForegroundService(Intent(context,ProjectionService::class.java).putExtra("launchHomeAtBoot",boot)) }
    }
}
