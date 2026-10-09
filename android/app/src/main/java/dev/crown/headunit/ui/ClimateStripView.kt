package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.os.Handler
import android.os.Looper
import dev.crown.headunit.R
import dev.crown.headunit.model.*

/** Collapsed 1280×88 controls expand upward to 176 pixels; reference icons retain their original aspect ratio. */
class ClimateStripView(context:Context,act:(VehicleAction)->Unit,menu:()->Unit,private val alwaysExpanded:Boolean = false,private val interacting:(Boolean)->Unit = {},private val resized:(Boolean)->Unit = {}):ViewGroup(context) {
    private val fonts=CrownFonts(context)
    private val paint=Paint()
    private data class Placement(val view:View,val x:Int,val y:Int,val w:Int,val h:Int)
    private val placements=mutableListOf<Placement>()
    private val renderers=mutableListOf<(VehicleState,Boolean,Boolean)->Unit>()
    private var scale=1f
    private var expanded=alwaysExpanded
    private val main=Handler(Looper.getMainLooper())
    private val collapse=Runnable { setExpanded(false) }
    private lateinit var expandButton:CrownButton
    private fun setExpanded(value:Boolean) {
        if(alwaysExpanded || expanded==value) return
        expanded=value; expandButton.displayLabel=if(value) "▼" else "▲"
        expandButton.contentDescription=if(value) "Collapse climate controls" else "Expand climate controls"
        resized(value); requestLayout(); invalidate()
        main.removeCallbacks(collapse)
        if(value) main.postDelayed(collapse,8000)
    }
    init {
        setWillNotDraw(false)
        fun button(label:String,x:Int,y:Int,w:Int,h:Int,icon:Int?=null,indicator:Boolean=false,description:String=label,click:()->Unit):CrownButton {
            return CrownButton(context,fonts,w,h,label,icon,indicator,description=description).also {
                if(label=="Menu") { it.textSizeOverride=37.8f }
                it.setOnClickListener { click() }; place(it,x,y,w+8,h+8)
            }
        }
        fun temperature(passenger:Boolean,x:Int) {
            val zone=if(passenger) "Passenger" else "Driver"
            val down=button("",x,10,64,64,R.drawable.climate_temperature_down,description="Decrease $zone temperature") { act(VehicleAction.TemperatureStep(passenger,-1)) }
            val readout=TemperatureReadout(context,fonts); place(readout,x+80,10,200,72)
            val up=button("",x+296,10,64,64,R.drawable.climate_temperature_up,description="Increase $zone temperature") { act(VehicleAction.TemperatureStep(passenger,1)) }
            renderers.add { s,writable,_ ->
                val temp=if(passenger) s.passenger else s.driver
                readout.value=TemperatureDisplay.label(context,temp); readout.contentDescription="$zone temperature ${TemperatureDisplay.label(context,temp)}"
                down.actionAvailable=writable && temp!=Temperature.Unknown && temp!=Temperature.Low
                up.actionAvailable=writable && temp!=Temperature.Unknown && temp!=Temperature.High
            }
        }
        temperature(true,24); temperature(false,896)
        val dual=button("DUAL",if(alwaysExpanded) 506 else 416,10,124,64,indicator=true) { act(VehicleAction.Toggle(ToggleControl.DUAL)) }
        val ac=button("A / C",if(alwaysExpanded) 650 else 560,10,124,64,indicator=true) { act(VehicleAction.Toggle(ToggleControl.AC)) }
        expandButton=button("▲",704,10,128,64,description="Expand climate controls") { setExpanded(!expanded) }
        renderers.add { s,writable,_ -> dual.selectedState=s.dual==true; ac.selectedState=s.ac==true; dual.actionAvailable=writable && s.dual!=null; ac.actionAvailable=writable && s.ac!=null }
        val modes=listOf(Airflow.FACE to R.drawable.climate_face,Airflow.FACE_FEET to R.drawable.climate_face_feet,Airflow.FEET to R.drawable.climate_feet,Airflow.FEET_WINDSHIELD to R.drawable.climate_feet_defrost)
        modes.forEachIndexed { index,entry ->
            val b=button("",24+index*124,96,104,64,entry.second,description="Airflow ${entry.first.name.lowercase().replace('_',' ')}") { act(VehicleAction.SelectAirflow(entry.first)) }
            renderers.add { s,_,writable -> b.selectedState=s.airflow==entry.first; b.actionAvailable=writable }
        }
        if(alwaysExpanded) place(object:DesignView(context,116f,72f) {
            override fun onDraw(canvas:Canvas) { start(canvas); icon(canvas,R.drawable.climate_fan,34f,8f,48,CrownPalette.cream); canvas.restore() }
        },524,96,116,72)
        else button("Menu",524,96,116,64) { menu() }
        listOf(1,2,3,4,7).forEachIndexed { index,level ->
            val label=when(level) { 1->"LO"; 3->"M"; 7->"HI"; else->"" }
            val b=button(label,656+index*124,96,104,64,if(label.isEmpty()) R.drawable.climate_step else null,description="Fan speed $level") { act(VehicleAction.SelectFan(level)) }
            renderers.add { s,writable,_ -> b.selectedState=s.fan==level; b.actionAvailable=writable && s.fan!=null }
        }
    }
    private fun place(view:View,x:Int,y:Int,w:Int,h:Int) { placements.add(Placement(view,x,y,w,h)); addView(view) }
    fun update(state:VehicleState,writable:Boolean,airflowWritable:Boolean) {
        renderers.forEach { it(state,writable,airflowWritable) }
        updateVisibility()
    }
    private fun updateVisibility() {
        placements.forEach {
            val hidden=(it.y>=96 && !expanded) || (alwaysExpanded && it.view===expandButton)
            it.view.visibility=if(hidden) View.GONE else if(!it.view.isEnabled && it.view is CrownButton) View.INVISIBLE else View.VISIBLE
        }
    }
    override fun onMeasure(widthSpec:Int,heightSpec:Int) {
        val w=MeasureSpec.getSize(widthSpec); val h=MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(w,h); scale=w/1280f
        placements.forEach { it.view.measure(MeasureSpec.makeMeasureSpec((it.w*scale).toInt(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec((it.h*scale).toInt(),MeasureSpec.EXACTLY)) }
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        updateVisibility()
        placements.forEach {
            val extra=it.y>=96
            val x=(it.x*scale).toInt()
            val y=((if(extra) it.y-88 else it.y+(if(expanded) 88 else 0))*scale).toInt()
            it.view.layout(x,y,x+it.view.measuredWidth,y+it.view.measuredHeight)
        }
    }
    override fun onDraw(canvas:Canvas) {
        paint.color=CrownPalette.background
        canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint)
    }
    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN) { main.removeCallbacks(collapse); interacting(true) }
        val handled=super.dispatchTouchEvent(event)
        if(expanded && !alwaysExpanded && event.actionMasked in listOf(MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL)) main.postDelayed(collapse,8000)
        if(event.actionMasked in listOf(MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL)) interacting(false)
        return handled
    }
    fun collapseControls() { setExpanded(false) }
    override fun onDetachedFromWindow() { main.removeCallbacksAndMessages(null); super.onDetachedFromWindow() }
}
