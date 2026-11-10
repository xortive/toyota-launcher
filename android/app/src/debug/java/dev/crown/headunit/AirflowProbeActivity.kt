package dev.crown.headunit

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import dev.crown.headunit.model.*
import dev.crown.headunit.ui.*
import org.json.JSONObject
import java.io.File

/** Synthetic feedback presentation only; no CAN commands, subscriptions or vehicle changes. */
class AirflowProbeActivity:Activity() {
    override fun onCreate(saved:Bundle?) {
        super.onCreate(saved)
        var state=VehicleState.demo()
        val selection=AirflowSelection().apply { start(state.airflow,Airflow.FEET_WINDSHIELD) }
        var stage=0
        val strip=ClimateStripView(this,{}, {},alwaysExpanded=true)
        val popup=ClimateOsdView(this,{}, {},{})
        val caption=TextView(this).apply { text="Synthetic airflow feedback: confirmed selection and requested target" }
        val container=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setBackgroundColor(CrownPalette.background)
            addView(caption,LinearLayout.LayoutParams(-1,50))
            addView(strip,LinearLayout.LayoutParams(-1,176))
            addView(popup,LinearLayout.LayoutParams(-1,280))
        }
        val next=Button(this).apply { text="Next feedback"; contentDescription="Next airflow feedback" }
        container.addView(next,LinearLayout.LayoutParams(-1,80))
        fun render() {
            val presented=state.withAirflowRequest(selection.target)
            strip.update(presented,true,true); popup.update(presented,true,true)
            val report=JSONObject().put("scope","Synthetic airflow UI; no CAN execution")
                .put("confirmed",presented.airflow?.name).put("requested",presented.requestedAirflow?.name)
                .put("changing",presented.airflowChanging).put("stage",stage)
            File(filesDir,"airflow-probe.json").writeText(report.toString(2))
        }
        next.setOnClickListener {
            val mode=listOf(Airflow.FACE_FEET,Airflow.FEET,Airflow.FEET_WINDSHIELD).getOrNull(stage)
            if(mode!=null) { stage++; state=state.simulate(VehicleAction.SelectAirflow(mode)); selection.feedback(state.airflow) }
            render()
        }
        setContentView(container); render()
    }
}
