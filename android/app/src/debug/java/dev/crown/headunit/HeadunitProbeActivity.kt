package dev.crown.headunit

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import dev.crown.headunit.headunit.HeadunitRepository
import org.json.JSONObject

/** Read-only inventory in Crown's ordinary UID. Does not start an AP or change audio. */
class HeadunitProbeActivity:Activity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val repo=HeadunitRepository.get(this)
        Handler(Looper.getMainLooper()).postDelayed({
            val s=repo.sound
            val report=JSONObject().put("values",JSONObject(s.values.mapKeys { it.key.toString() }))
                .put("eq",JSONObject(s.eq.mapKeys { it.key.toString() })).put("frequencies",JSONObject(s.frequencies.mapKeys { it.key.toString() }))
                .put("sources",JSONObject(s.sources.mapKeys { it.key.toString() })).put("balance",s.balance).put("fade",s.fade)
                .put("subLowPass",s.subLowPass).put("display",JSONObject(repo.display.mapKeys { it.key.toString() }))
            val wifi=applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
            try {
                val config=wifi.javaClass.getMethod("getWifiApConfiguration").invoke(wifi) as? android.net.wifi.WifiConfiguration
                report.put("hotspotConfigReadable",config!=null) // Never expose credentials.
            } catch(e:Exception) { report.put("hotspotConfigReadable",false).put("hotspotError",(e.cause ?: e).javaClass.simpleName) }
            java.io.File(filesDir,"headunit-probe.json").writeText(report.toString(2))
            android.util.Log.i("CrownHeadunitProbe",report.toString())
            finish()
        },3000)
    }
}
