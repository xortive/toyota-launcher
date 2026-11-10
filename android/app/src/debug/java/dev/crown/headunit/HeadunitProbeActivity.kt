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
            val media=dev.crown.headunit.media.MediaRepository.get(this)
            val bt=media.bluetooth
            val report=JSONObject().put("values",JSONObject(s.values.mapKeys { it.key.toString() }))
                .put("eq",JSONObject(s.eq.mapKeys { it.key.toString() })).put("frequencies",JSONObject(s.frequencies.mapKeys { it.key.toString() }))
                .put("sources",JSONObject(s.sources.mapKeys { it.key.toString() })).put("balance",s.balance).put("fade",s.fade)
                .put("subLowPass",s.subLowPass).put("display",JSONObject(repo.display.mapKeys { it.key.toString() }))
            report.put("phoneMode",media.chosenMode()?.name).put("selectedSource",media.policy.selected?.name)
                .put("btLinked",bt.linked).put("btMusicConnected",bt.musicConnected).put("btPhonePhase",bt.phone.phase)
                .put("btLocalIdentityReady",bt.localAddress!=null && bt.localName.isNotBlank()).put("btPhoneKnown",bt.address!=null)
                .put("projectionStatus",dev.crown.headunit.projection.ProjectionService.instance?.status)
                .put("projectionState",dev.crown.headunit.projection.ProjectionService.instance?.nativeState)
            runCatching {
                val properties=Class.forName("android.os.SystemProperties")
                val get=properties.getMethod("get",String::class.java,String::class.java)
                fun value(key:String)=get.invoke(null,key,"") as String
                val type=value("sys.fyt.radio_type").toIntOrNull()
                val ms=when(value("persist.lsec.radio.ms_handler").lowercase()) {
                    "1","true","y","yes","on" -> true
                    "","0","false","n","no","off" -> false // Installed factory default is false.
                    else -> null
                }
                val capability=JSONObject().put("readable",true).put("type",type)
                    .put("configuredOwner",dev.crown.headunit.media.NativeRadioOwnerProfile.configured(type,ms).name)
                    .put("sensitivityStep",value("ro.fyt.sensstep").toIntOrNull())
                    .put("supportBits",value("persist.fyt.fm.surport").toIntOrNull())
                    .put("scope","Configuration only; not proof of a running or exclusive tuner owner")
                report.put("radioCapabilities",capability)
            }.onFailure { report.put("radioCapabilities",JSONObject().put("readable",false).put("errorType",it.javaClass.simpleName)) }
            try {
                val name="toyota-socket-rebind-probe-${android.os.Process.myPid()}"
                repeat(3) {
                    val receiver=dev.crown.headunit.projection.ProjectionVideoReceiver(null,dev.crown.headunit.projection.ProjectionViewport(),{},name)
                    receiver.start(); Thread.sleep(30); receiver.close()
                }
                report.put("videoSocketRebindPassed",true)
            } catch(e:Exception) { report.put("videoSocketRebindPassed",false).put("socketError",e.message) }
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
