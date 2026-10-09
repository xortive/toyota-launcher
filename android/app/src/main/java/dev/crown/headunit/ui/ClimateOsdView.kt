package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import dev.crown.headunit.R
import dev.crown.headunit.model.*

/** Native popup controls share assets and confirmed-state behavior with the main app. */
class ClimateOsdView(context:Context,private val act:(VehicleAction)->Unit,
                     private val open:()->Unit,private val interacting:(Boolean)->Unit):ViewGroup(context) {
    private val fonts=CrownFonts(context)
    private val paint=Paint()
    private data class Placement(val view:View,val x:Int,val y:Int,val w:Int,val h:Int)
    private val placements=mutableListOf<Placement>()
    private val renderers=mutableListOf<(VehicleState,Boolean,Boolean)->Unit>()
    private var scale=1f
    init {
        setWillNotDraw(false); clipChildren=false
        val title=CrownLabel(context,fonts,270,42,"エアコン",28f,gradient=true)
        title.isClickable=true; title.setOnClickListener { open() }; place(title,20,0,270,42)
        val flags=CrownLabel(context,fonts,850,42,"",22f,align=Paint.Align.RIGHT)
        place(flags,340,0,850,42)
        renderers.add { s,_,_ -> flags.value=listOfNotNull(
            "OFF".takeIf { s.power==false },"A / C".takeIf { s.ac==true },"AUTO".takeIf { s.auto==true },
            "DUAL".takeIf { s.dual==true },"REC".takeIf { s.recirculation==true },
            "FRONT".takeIf { s.frontDefrost==true },"REAR".takeIf { s.rearDefogger==true }).joinToString("   ") }
        temperature(true,20); temperature(false,826)
        val modes=listOf(Airflow.FACE to R.drawable.climate_face,Airflow.FACE_FEET to R.drawable.climate_face_feet,
            Airflow.FEET to R.drawable.climate_feet,Airflow.FEET_WINDSHIELD to R.drawable.climate_feet_defrost)
        for((index,entry) in modes.withIndex()) {
            val b=button("",20+index*112,170,92,92,entry.second,"Airflow ${entry.first.name.lowercase().replace('_',' ')}") { act(VehicleAction.SelectAirflow(entry.first)) }
            renderers.add { s,_,airflow -> b.selectedState=s.airflow==entry.first; b.actionAvailable=airflow }
        }
        place(object:DesignView(context,324f,50f) {
            override fun onDraw(canvas:Canvas) {
                start(canvas); paint.shader=null; paint.color=CrownPalette.cream; paint.strokeWidth=2f
                canvas.drawLine(0f,25f,132f,25f,paint); canvas.drawLine(192f,25f,324f,25f,paint)
                icon(canvas,R.drawable.climate_fan,142f,5f,40,CrownPalette.cream); canvas.restore()
            }
        },445,69,324,50)
        for((index,level) in listOf(1,2,3,4,7).withIndex()) {
            val name=when(level) { 1->"LO"; 3->"M"; 7->"HI"; else->"" }
            val b=button(name,532+index*132,170,108,92,if(name.isEmpty()) R.drawable.climate_step else null,"Fan speed $level") { act(VehicleAction.SelectFan(level)) }
            renderers.add { s,writable,_ -> b.selectedState=s.fan==level; b.actionAvailable=writable && s.fan!=null }
        }
    }
    private fun temperature(passenger:Boolean,x:Int) {
        val zone=if(passenger) "Passenger" else "Driver"
        val down=button("",x,56,64,90,R.drawable.climate_temperature_down,"Decrease $zone temperature") { act(VehicleAction.TemperatureStep(passenger,-1)) }
        val readout=TemperatureReadout(context,fonts); place(readout,x+84,56,200,86)
        val up=button("",x+304,56,64,90,R.drawable.climate_temperature_up,"Increase $zone temperature") { act(VehicleAction.TemperatureStep(passenger,1)) }
        renderers.add { s,writable,_ ->
            val temp=if(passenger) s.passenger else s.driver
            readout.value=TemperatureDisplay.label(context,temp); readout.contentDescription="$zone temperature ${TemperatureDisplay.label(context,temp)}"
            down.actionAvailable=writable && temp!=Temperature.Unknown && temp!=Temperature.Low
            up.actionAvailable=writable && temp!=Temperature.Unknown && temp!=Temperature.High
        }
    }
    private fun button(label:String,x:Int,y:Int,w:Int,h:Int,icon:Int?,description:String,click:()->Unit):CrownButton {
        val b=CrownButton(context,fonts,w,h,label,icon,description=description)
        b.setOnClickListener { click() }; place(b,x,y,w+8,h+8); return b
    }
    private fun place(view:View,x:Int,y:Int,w:Int,h:Int) { placements.add(Placement(view,x,y,w,h)); addView(view) }
    fun update(state:VehicleState,writable:Boolean,airflowWritable:Boolean) { renderers.forEach { it(state,writable,airflowWritable) } }
    override fun onMeasure(widthSpec:Int,heightSpec:Int) {
        val w=MeasureSpec.getSize(widthSpec); val h=MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(w,h); scale=w/1214f
        for(p in placements) p.view.measure(MeasureSpec.makeMeasureSpec((p.w*scale).toInt(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec((p.h*scale).toInt(),MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        for(p in placements) { val x=(p.x*scale).toInt(); val y=(p.y*scale).toInt(); p.view.layout(x,y,x+p.view.measuredWidth,y+p.view.measuredHeight) }
    }
    override fun onDraw(canvas:Canvas) {
        canvas.save(); canvas.scale(scale,scale)
        paint.color=CrownPalette.shadow; canvas.drawRect(0f,0f,1214f,288f,paint)
        paint.color=CrownPalette.background; canvas.drawRect(0f,0f,1206f,280f,paint)
        paint.color=Color.argb(18,172,198,194)
        var y=44f
        while(y<272f) { canvas.drawRect(12f,y,1194f,y+4,paint); y+=12 }
        canvas.restore()
    }
    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN) interacting(true)
        val handled=super.dispatchTouchEvent(event)
        if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL) interacting(false)
        return handled
    }
}
