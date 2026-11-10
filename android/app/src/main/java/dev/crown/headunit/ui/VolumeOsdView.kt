package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import dev.crown.headunit.headunit.HeadunitState

class VolumeOsdView(context:Context,private val step:(Boolean)->Unit,private val toggleMute:()->Unit):ViewGroup(context) {
    private val fonts=CrownFonts(context)
    private val paint=Paint()
    private data class Placement(val view:View,val x:Int,val y:Int,val w:Int,val h:Int)
    private val placements=mutableListOf<Placement>()
    private var scale=1f
    private var state=HeadunitState()
    private val label=CrownLabel(context,fonts,178,48,"VOLUME",30f,gradient=true)
    private val value=CrownLabel(context,fonts,178,62,"—",48f,numeric=true)
    private val minus=CrownButton(context,fonts,88,86,"−",description="Lower volume")
    private val plus=CrownButton(context,fonts,88,86,"+",description="Raise volume")
    private val mute=CrownButton(context,fonts,150,86,"MUTE",indicator=true,description="Toggle mute")
    init {
        setWillNotDraw(false)
        place(label,18,8,178,48); place(value,18,57,178,62)
        place(minus,214,24,96,94); place(mute,718,24,158,94); place(plus,896,24,96,94)
        minus.setOnClickListener { step(false) }; plus.setOnClickListener { step(true) }; mute.setOnClickListener { toggleMute() }
    }
    fun update(next:HeadunitState) {
        state=next; value.value=next.volume?.toString() ?: "—"
        contentDescription=next.knownVolumeMaximum?.let { "Volume range 0 to $it" } ?: "Volume range not reported"
        mute.selectedState=next.muted==true; mute.actionAvailable=next.muted!=null && next.connected
        minus.actionAvailable=next.volumeStepAllowed(false); plus.actionAvailable=next.volumeStepAllowed(true)
        invalidate()
    }
    private fun place(view:View,x:Int,y:Int,w:Int,h:Int) { placements.add(Placement(view,x,y,w,h)); addView(view) }
    override fun onMeasure(w:Int,h:Int) {
        val width=MeasureSpec.getSize(w); setMeasuredDimension(width,MeasureSpec.getSize(h)); scale=width/1008f
        for(p in placements)p.view.measure(MeasureSpec.makeMeasureSpec((p.w*scale).toInt(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec((p.h*scale).toInt(),MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        for(p in placements) { val x=(p.x*scale).toInt(); val y=(p.y*scale).toInt(); p.view.layout(x,y,x+p.view.measuredWidth,y+p.view.measuredHeight) }
    }
    override fun onDraw(canvas:Canvas) {
        canvas.save(); canvas.scale(scale,scale)
        paint.color=CrownPalette.shadow; canvas.drawRect(0f,0f,1008f,136f,paint)
        paint.color=CrownPalette.background; canvas.drawRect(0f,0f,1000f,128f,paint)
        val maximum=state.knownVolumeMaximum
        if(maximum==null) {
            paint.typeface=fonts.light; paint.textSize=22f; paint.textAlign=Paint.Align.CENTER; paint.color=CrownPalette.cream
            canvas.drawText("Range not reported",508f,78f,paint)
        }
        repeat(maximum ?: 0) { i ->
            paint.color=if(state.muted!=true && i<(state.volume ?: 0))CrownPalette.yellow else CrownPalette.shadow
            val spacing=360f/maximum!!
            canvas.drawRect(328f+i*spacing,43f,328f+i*spacing+spacing*.6f,95f,paint)
        }
        canvas.restore()
    }
}
