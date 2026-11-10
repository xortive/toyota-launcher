package dev.crown.headunit.projection

import android.content.*
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.*
import java.util.UUID

/** Privileged Android 10 SoftAP + tethering. All state is confined to the service worker. */
class WirelessHotspot(private val context:Context,private val handler:Handler,
    private val dispatch:(()->Unit)->Unit,private val ready:(Long,WifiConfiguration,AutoWifiNetwork)->Unit,
    private val failed:(Long,String,Boolean)->Unit,private val lost:(Long)->Unit):AutoCloseable {
    private val wifi=context.applicationContext.getSystemService(WifiManager::class.java)
    private val connectivity=context.getSystemService(ConnectivityManager::class.java)
    private val prefs=context.getSharedPreferences("projection-hotspot",Context.MODE_PRIVATE)
    private var generation=0L
    private var owner:Long?=null
    private var config:WifiConfiguration?=null
    private var pending=false
    private var started=false
    private var borrowed=false
    private var apEnabled=false
    private var tethered=emptyList<String>()
    private var delivered=false
    private var closing=false
    private var restoreRequested=false
    private var onClosed:((Boolean)->Unit)?=null
    private var restoration:Runnable?=null
    private var restoreAttempts=0
    private val restorationState=WifiRestoration(prefs.getBoolean("restoreWifi",false))
    @Volatile private var disposed=false
    private val receiver=object:BroadcastReceiver() {
        override fun onReceive(context:Context,intent:Intent) {
            if(disposed)return
            try { dispatch { if(!disposed)changed(intent) } } catch(_:java.util.concurrent.RejectedExecutionException) { /* Probe owner has retired. */ }
        }
    }
    init {
        val filter=IntentFilter().apply { addAction(WifiManager.WIFI_STATE_CHANGED_ACTION); addAction(AP_ACTION); addAction(TETHER_ACTION) }
        if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,filter,Context.RECEIVER_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") context.registerReceiver(receiver,filter)
    }
    private fun invoke(target:Any,name:String,vararg args:Any?):Any? {
        val method=target.javaClass.methods.single { it.name==name && it.parameterTypes.size==args.size }
        return method.invoke(target,*args)
    }
    /** Read-only capability gate runs before any Wi-Fi or AP mutation. */
    fun probe():String?=runCatching {
        check(Build.VERSION.SDK_INT in 26..30) { "Privileged projection hotspot needs the Android 8–11 headunit API" }
        check(listOf("android.permission.NETWORK_STACK","android.permission.MAINLINE_NETWORK_STACK").any { context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED }) {
            "Provision Crown with privileged NETWORK_STACK access and hidden SoftAP/tethering APIs"
        }
        check(context.checkSelfPermission("android.permission.TETHER_PRIVILEGED")==PackageManager.PERMISSION_GRANTED) { "Provision Crown with privileged TETHER_PRIVILEGED access" }
        check(context.checkSelfPermission("android.permission.CONNECTIVITY_INTERNAL")==PackageManager.PERMISSION_GRANTED) { "Provision Crown with CONNECTIVITY_INTERNAL access for US Wi-Fi country configuration" }
        // Android 10 checks WRITE_SETTINGS when no carrier provisioning app is configured.
        check(android.provider.Settings.System.canWrite(context)) { "Provision Crown with WRITE_SETTINGS access for headunit tethering" }
        check(context.checkSelfPermission("android.permission.OVERRIDE_WIFI_CONFIG")==PackageManager.PERMISSION_GRANTED) { "Provision Crown with OVERRIDE_WIFI_CONFIG access for saved hotspot configuration" }
        listOf("startSoftAp","stopSoftAp","getWifiApConfiguration","setWifiApConfiguration","getWifiApState","setCountryCode","getCountryCode").forEach { name -> check(wifi.javaClass.methods.any { it.name==name }) { "Hidden Wi-Fi API unavailable: $name" } }
        check(connectivity.javaClass.methods.any { it.name=="startTethering" && it.parameterTypes.size==4 }) { "Hidden tethering API unavailable" }
        check(invoke(connectivity,"isTetheringSupported")==true) { "Headunit Wi-Fi tethering is unavailable" }
        invoke(wifi,"getWifiApConfiguration") // Includes permission/hidden API enforcement.
        callback { } // Verify linkage before disabling ordinary Wi-Fi.
    }.exceptionOrNull()?.let { (it.cause ?: it).message ?: "Privileged hotspot setup is unavailable" }
    private fun callback(result:(Int)->Unit)=TetheringBridge.callback(context,result)
    /** Adopt a live native session without cycling its AP. Unowned networks are borrowed. */
    fun adopt(attempt:Long):Boolean {
        if(owner==attempt)return true
        if(owner!=null || closing || probe()!=null)return false
        return runCatching {
            if((invoke(wifi,"getWifiApState") as Int)!=13 || wifi.wifiState!=WifiManager.WIFI_STATE_DISABLED)return false
            val saved=invoke(wifi,"getWifiApConfiguration") as? WifiConfiguration ?: return false
            if(!HotspotPolicy.validCredentials(saved.SSID,saved.preSharedKey) || !saved.allowedKeyManagement.get(4))return false
            val interfaces=(invoke(connectivity,"getTetheredIfaces") as? Array<*>)?.filterIsInstance<String>().orEmpty()
            val network=AutoWifiNetworkLocator.find(saved,interfaces.toSet()) ?: return false
            config=saved; owner=attempt; generation++; started=true; apEnabled=true; tethered=interfaces; delivered=true
            borrowed=!prefs.getBoolean("ownedAp",false)
            ready(attempt,saved,network); true
        }.getOrDefault(false)
    }
    val hasOwnedAp get()=prefs.getBoolean("ownedAp",false)
    fun recoverAbandoned(done:(Boolean)->Unit) {
        if(!prefs.getBoolean("ownedAp",false)) { done(true); return }
        probe()?.let { done(false); return }
        runCatching {
            if((invoke(wifi,"getWifiApState") as Int)==11) { prefs.edit().remove("ownedAp").apply(); done(true) }
            else { owner=-1; started=true; stop(true,done) }
        }.onFailure { done(false) }
    }
    private fun radio():HotspotPolicy.Radio {
        val properties=Class.forName("android.os.SystemProperties")
        val get=properties.getMethod("getInt",String::class.java,Int::class.javaPrimitiveType)
        invoke(wifi,"setCountryCode","US")
        val country=invoke(wifi,"getCountryCode") as? String
        check(country.equals("US",ignoreCase=true)) { "Headunit did not apply US Wi-Fi country code" }
        val supported=runCatching { invoke(wifi,"isDualBandSupported")==true }.getOrDefault(false) || wifi.is5GHzBandSupported
        val five=supported
        val preferredChannel=get.invoke(null,"syu.wifi.apChannel",-1) as Int
        val selected=HotspotPolicy.radio(preferredChannel,five)
        ProjectionDiagnostics.record("radio-selection country=US fiveGhzSupported=$supported configuredBand=${selected.band} configuredChannel=${selected.channel}")
        return selected
    }
    fun discoveryBand():Int=runCatching { radio().band }.getOrDefault(0)
    private fun configuration():WifiConfiguration {
        val saved=invoke(wifi,"getWifiApConfiguration") as? WifiConfiguration
        val value=if(saved!=null && HotspotPolicy.validCredentials(saved.SSID,saved.preSharedKey)) WifiConfiguration::class.java.getConstructor(WifiConfiguration::class.java).newInstance(saved) else WifiConfiguration().apply {
            SSID="CrownProjection"; preSharedKey=UUID.randomUUID().toString().replace("-","").take(24)
            allowedKeyManagement.set(4) // WifiConfiguration.KeyMgmt.WPA2_PSK, hidden on Android 10.
        }
        value.allowedKeyManagement.clear(); value.allowedKeyManagement.set(4)
        value.allowedPairwiseCiphers.clear(); value.allowedPairwiseCiphers.set(WifiConfiguration.PairwiseCipher.CCMP)
        value.allowedGroupCiphers.clear(); value.allowedGroupCiphers.set(WifiConfiguration.GroupCipher.CCMP)
        val radio=radio()
        value.javaClass.getField("apBand").setInt(value,radio.band); value.javaClass.getField("apChannel").setInt(value,radio.channel)
        check(invoke(wifi,"setWifiApConfiguration",value)==true) { "Cannot save projection AP configuration" }
        return invoke(wifi,"getWifiApConfiguration") as? WifiConfiguration ?: error("Saved AP configuration unavailable")
    }
    fun ensure(attempt:Long) {
        if(owner==attempt) { if(delivered)reportReady(); return }
        if(owner!=null || closing) { failed(attempt,"Another hotspot owner is still releasing Wi-Fi",false); return }
        probe()?.let { failed(attempt,it,false); return }
        if(adopt(attempt))return
        try {
            check((invoke(wifi,"getWifiApState") as Int)==11) { "An existing hotspot must be stopped before Crown takes ownership" }
            config=configuration(); owner=attempt; generation++; pending=true; delivered=false
            restorationState.takeover(wifi.isWifiEnabled || wifi.wifiState==WifiManager.WIFI_STATE_ENABLING)
            restoration?.let(handler::removeCallbacks); restoration=null; restoreRequested=false
            if(wifi.isWifiEnabled || wifi.wifiState==WifiManager.WIFI_STATE_ENABLING) {
                prefs.edit().putBoolean("restoreWifi",true).apply()
                @Suppress("DEPRECATION") check(wifi.setWifiEnabled(false)) { "Ordinary Wi-Fi disable was rejected" }
            } else if(wifi.wifiState==WifiManager.WIFI_STATE_DISABLED)startAp()
        } catch(e:Throwable) { failed(attempt,(e.cause ?: e).message ?: "Privileged hotspot operation failed",false) }
    }
    private fun startAp() {
        if(!pending || started || closing)return
        val attempt=owner ?: return
        val epoch=generation
        try {
            started=true; prefs.edit().putBoolean("ownedAp",true).apply()
            check(invoke(wifi,"startSoftAp",config)==true) { "SoftAP start was rejected" }
            val listener=callback { result -> dispatch {
                if(generation==epoch && owner==attempt && !closing && result!=0)failed(attempt,"Headunit tethering start failed",true)
            } }
            invoke(connectivity,"startTethering",0,false,listener,handler)
        } catch(e:Throwable) { failed(attempt,(e.cause ?: e).message ?: "SoftAP/tethering start failed",true) }
    }
    private fun changed(intent:Intent) {
        when(intent.action) {
            WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                if(restoreRequested && wifi.wifiState==WifiManager.WIFI_STATE_ENABLED)restoreWifi()
                if(wifi.wifiState==WifiManager.WIFI_STATE_DISABLED) {
                    if(closing || restoreRequested)restoreWifi() else startAp()
                }
            }
            AP_ACTION -> {
                val state=intent.getIntExtra("wifi_state",-1)
                apEnabled=state==13
                if(closing && state==11)completeClose(true)
                else if(owner!=null && state in listOf(11,14) && started && !closing)lost(owner!!)
                if(apEnabled && !closing)reportReady()
            }
            TETHER_ACTION -> {
                val old=tethered
                tethered=intent.getStringArrayListExtra("tetherArray").orEmpty()
                if(!closing && owner!=null && delivered && old.isNotEmpty() && tethered.isEmpty())lost(owner!!)
                if(!closing && apEnabled)reportReady()
            }
        }
    }
    private fun reportReady(rechecks:Int=0) {
        val attempt=owner ?: return
        val value=config ?: return
        if(!apEnabled || closing || tethered.isEmpty() || wifi.wifiState!=WifiManager.WIFI_STATE_DISABLED)return
        val network=AutoWifiNetworkLocator.find(value,tethered.toSet())
        if(network!=null) { pending=false; delivered=true; ready(attempt,value,network) }
        else if(rechecks<20) {
            // Bounded interface/DHCP readiness check after a tether event, never session polling.
            val epoch=generation
            handler.postDelayed({ dispatch { if(generation==epoch)reportReady(rechecks+1) } },250)
        }
    }
    fun stop(keepWifiDisabled:Boolean,done:(Boolean)->Unit) {
        if(borrowed) {
            borrowed=false; generation++; owner=null; started=false; apEnabled=false; tethered=emptyList(); delivered=false; config=null
            done(true); return
        }
        if(owner==null && !started) { if(!keepWifiDisabled)restore(); done(true); return }
        generation++; closing=true; pending=false; delivered=false; restoreRequested=!keepWifiDisabled; restorationState.end(keepWifiDisabled); onClosed=done
        try {
            invoke(connectivity,"stopTethering",0)
            check(invoke(wifi,"stopSoftAp")==true) { "SoftAP stop rejected" }
            if((invoke(wifi,"getWifiApState") as Int)==11)completeClose(true)
        } catch(e:Throwable) { completeClose(false) }
    }
    private fun completeClose(clean:Boolean) {
        if(clean)prefs.edit().remove("ownedAp").apply()
        owner=null; started=false; apEnabled=false; tethered=emptyList(); closing=false; config=null
        if(restoreRequested)restoreWifi()
        val callback=onClosed; onClosed=null; callback?.invoke(clean)
    }
    fun restore() { restoreRequested=true; restorationState.end(false); restoreAttempts=0; restoreWifi() }
    private fun restoreWifi() {
        if(!restorationState.shouldEnable || owner!=null || closing)return
        if(wifi.wifiState==WifiManager.WIFI_STATE_ENABLED) { restorationState.observedEnabled(); prefs.edit().remove("restoreWifi").apply(); return }
        @Suppress("DEPRECATION") val accepted=runCatching { wifi.setWifiEnabled(true) }.getOrDefault(false)
        // Retain the recovery marker until enabled is observed. Also covers cancellation mid-disable.
        if(accepted && restoreAttempts++<10) {
            val epoch=generation
            restoration=Runnable { dispatch { if(generation==epoch)restoreWifi() } }.also { handler.postDelayed(it,500) }
        }
    }
    fun disposeObserver() { disposed=true; runCatching { context.unregisterReceiver(receiver) } }
    override fun close() { disposeObserver(); stop(false) { }; restore() }
    companion object {
        const val AP_ACTION="android.net.wifi.WIFI_AP_STATE_CHANGED"
        const val TETHER_ACTION="android.net.conn.TETHER_STATE_CHANGED"
    }
}
