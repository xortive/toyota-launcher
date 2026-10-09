package dev.crown.headunit.projection

import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper

/** Reproduces Car Link's AP -> native 225 handoff without needing its system UID. */
class WirelessHotspot(private val context:Context,private val ready:(WifiConfiguration)->Unit,private val status:(String)->Unit,private val stopped:()->Unit) {
    private val main=Handler(Looper.getMainLooper())
    private val manager=context.applicationContext.getSystemService(WifiManager::class.java)
    private var reservation:WifiManager.LocalOnlyHotspotReservation?=null
    private var pending=false
    private var generation=0
    private var lastAttempt=0L
    fun ensure() {
        if(Looper.myLooper()!=Looper.getMainLooper()) { main.post { ensure() }; return }
        reservation?.wifiConfiguration?.let { ready(it); return }
        if(pending || android.os.SystemClock.elapsedRealtime()-lastAttempt<15000) return
        if(context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            status("Allow location access in Crown to set up wireless CarPlay"); return
        }
        if(android.os.Build.VERSION.SDK_INT>=28 && !context.getSystemService(android.location.LocationManager::class.java).isLocationEnabled) {
            status("Enable Android location to set up wireless CarPlay"); return
        }
        val epoch=generation; pending=true; lastAttempt=android.os.SystemClock.elapsedRealtime()
        try {
            manager.startLocalOnlyHotspot(object:WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(value:WifiManager.LocalOnlyHotspotReservation) {
                    if(epoch!=generation) { value.close(); return }
                    pending=false
                    val config=value.wifiConfiguration
                    if(config==null) { value.close(); status("Wireless CarPlay network configuration unavailable"); return }
                    reservation=value; ready(config)
                }
                override fun onStopped() { if(epoch==generation) { pending=false; reservation=null; stopped(); status("Wireless CarPlay Wi-Fi stopped") } }
                override fun onFailed(reason:Int) { if(epoch==generation) { pending=false; stopped(); status("Wireless CarPlay Wi-Fi unavailable ($reason); USB remains available") } }
            },main)
            status("Preparing wireless CarPlay Wi-Fi")
        } catch(e:Exception) { pending=false; status("Wireless CarPlay Wi-Fi: ${(e.cause ?: e).javaClass.simpleName}") }
    }
    fun close() {
        if(Looper.myLooper()!=Looper.getMainLooper()) { main.post { close() }; return }
        generation++; pending=false; reservation?.close(); reservation=null; stopped()
    }
}
