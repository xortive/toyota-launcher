package dev.crown.headunit

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import dev.crown.headunit.headunit.HeadunitState
import dev.crown.headunit.ui.VolumeOsdView
import org.json.JSONObject
import org.json.JSONArray
import java.io.File

/** Synthetic volume feedback and relative commands only; no audio, Toolkit or physical knob writes. */
class VolumeCapabilityProbeActivity:Activity() {
    override fun onCreate(saved:Bundle?) {
        super.onCreate(saved)
        val maximum=intent.getIntExtra("maximum",0).takeIf { it in listOf(31,36,40) }
        var state=HeadunitState(connected=true,maximumVolume=maximum,values=mapOf(2 to intent.getIntExtra("volume",37),3 to 0))
        val commands=JSONArray()
        lateinit var view:VolumeOsdView
        fun render() {
            view.update(state)
            val report=JSONObject().put("scope","Synthetic volume UI; no physical audio or knob changes")
                .put("volume",state.volume).put("maximumKnown",state.knownVolumeMaximum!=null).put("commands",commands)
            File(filesDir,"volume-capability-probe.json").writeText(report.toString(2))
        }
        view=VolumeOsdView(this,{ up ->
            state.volumeStepCommand(up)?.let { command ->
                commands.put(JSONObject().put("code",command.command).put("arguments",JSONArray(command.values.toList())))
                state=state.apply(2,intArrayOf((state.volume!!+if(up)1 else -1).coerceIn(0,maximum ?: 40))); render()
            }
        },{ state=state.apply(3,intArrayOf(if(state.muted==true)0 else 1)); render() })
        val layout=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            addView(TextView(this@VolumeCapabilityProbeActivity).apply { text="Synthetic FYT volume capability" },LinearLayout.LayoutParams(-1,60))
            addView(view,LinearLayout.LayoutParams(-1,(resources.displayMetrics.widthPixels*136f/1008).toInt()))
        }
        setContentView(layout); render()
    }
}
