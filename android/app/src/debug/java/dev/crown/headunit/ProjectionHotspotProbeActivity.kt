package dev.crown.headunit

import android.app.Activity
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.crown.headunit.projection.WirelessHotspot
import org.json.JSONObject
import java.util.concurrent.Executors

/** Explicit, DUMP-protected hardware check. Writes no credentials and restores ordinary Wi-Fi. */
class ProjectionHotspotProbeActivity:Activity() {
    private val handler=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private lateinit var hotspot:WirelessHotspot
    private val report=JSONObject()
    private var stopping=false
    private var finished=false
    private var initiallyEnabled=false
    private val deadline=Runnable { worker.execute { stop("Hotspot preparation deadline") } }
    private val closeDeadline=Runnable { worker.execute { complete(false,false) } }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        if(!intent.getBooleanExtra("verify-hotspot",false)) { worker.shutdown(); finish(); return }
        val wifi=getSystemService(WifiManager::class.java)
        initiallyEnabled=wifi.isWifiEnabled
        report.put("scope","CC3L privileged hotspot readiness and restoration; no phone session")
            .put("initialWifiEnabled",initiallyEnabled).put("ready",false).put("completed",false)
        save()
        worker.execute {
            hotspot=WirelessHotspot(applicationContext,handler,{ action -> worker.execute(action) },{ _,_,network ->
                if(!stopping) {
                    report.put("ready",true).put("band",network.band).put("channel",network.channel)
                    stop(null)
                }
            },{ _,message,_ -> stop(message) },{ if(!stopping)stop("Hotspot transport lost") })
            val issue=hotspot.probe()
            report.put("preflightPassed",issue==null)
            if(issue!=null)stop(issue)
            else {
                handler.postDelayed(deadline,15000)
                hotspot.ensure(1)
            }
        }
    }

    private fun stop(issue:String?) {
        if(stopping)return
        stopping=true
        handler.removeCallbacks(deadline)
        if(issue!=null)report.put("issue",issue)
        val end=SystemClock.elapsedRealtime()+10000
        handler.postDelayed(closeDeadline,10000)
        hotspot.stop(false) { clean -> awaitRestoration(clean,end) }
    }

    private fun awaitRestoration(clean:Boolean,end:Long) {
        val wifi=getSystemService(WifiManager::class.java)
        val restored=if(initiallyEnabled)wifi.wifiState==WifiManager.WIFI_STATE_ENABLED else wifi.wifiState==WifiManager.WIFI_STATE_DISABLED
        if(restored || SystemClock.elapsedRealtime()>=end)complete(clean,restored)
        else handler.postDelayed({ worker.execute { awaitRestoration(clean,end) } },250)
    }

    private fun complete(clean:Boolean,restored:Boolean) {
        if(finished)return
        finished=true
        handler.removeCallbacks(closeDeadline)
        report.put("teardownClean",clean).put("wifiRestored",restored).put("completed",true)
            .put("success",report.optBoolean("ready") && clean && restored)
        save()
        // Permit in-flight disable/restore broadcasts to finish before retiring the observer.
        handler.postDelayed({ worker.execute { hotspot.disposeObserver(); worker.shutdown(); runOnUiThread { finish() } } },6000)
    }

    private fun save() { java.io.File(filesDir,"projection-hotspot-probe.json").writeText(report.toString(2)+"\n") }
}
