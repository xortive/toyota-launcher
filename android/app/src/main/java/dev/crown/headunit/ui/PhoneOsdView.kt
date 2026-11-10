package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import dev.crown.headunit.model.*
import java.util.Locale

class PhoneOsdView(context:Context,private val action:(PhoneAction)->Unit):ViewGroup(context) {
    private val fonts=CrownFonts(context)
    private val paint=Paint()
    private data class Placement(val view:View,val x:Int,val y:Int,val w:Int,val h:Int)
    private val placements=mutableListOf<Placement>()
    private var scale=1f
    private val phase=CrownLabel(context,fonts,520,42,"PHONE",26f,gradient=true)
    private val caller=CrownLabel(context,fonts,520,44,"",30f).apply { ellipsize=true }
    private val other=CrownLabel(context,fonts,520,36,"",26f).apply { ellipsize=true }
    private val time=CrownLabel(context,fonts,520,28,"",22f,numeric=true)
    private val answer=CrownButton(context,fonts,142,60,"ANSWER",description="Answer call")
    private val audio=CrownButton(context,fonts,142,60,"AUDIO",description="Switch call audio between phone and car")
    private val mute=CrownButton(context,fonts,142,60,"MUTE",indicator=true,description="Mute call microphone")
    private val end=CrownButton(context,fonts,142,60,"END",description="End or reject call")
    private val swap=CrownButton(context,fonts,142,60,"SWAP",description="Swap current and held calls")
    private val merge=CrownButton(context,fonts,142,60,"MERGE",description="Merge calls")
    private val current=CrownButton(context,fonts,142,60,"END CURRENT",description="End current call")
    private val held=CrownButton(context,fonts,142,60,"END HELD",description="End held call")
    init {
        setWillNotDraw(false)
        place(phase,20,0,520,42); place(caller,20,44,520,44); place(other,20,90,520,36); place(time,20,130,520,26)
        for((index,entry) in listOf(answer to PhoneAction.ANSWER,audio to PhoneAction.AUDIO,mute to PhoneAction.MUTE,end to PhoneAction.END).withIndex()) {
            place(entry.first,562+index*158,8,150,68); entry.first.textSizeOverride=26f; entry.first.setOnClickListener { action(entry.second) }
        }
        for((index,entry) in listOf(swap to PhoneAction.SWAP,merge to PhoneAction.MERGE,current to PhoneAction.END_CURRENT,held to PhoneAction.END_HELD).withIndex()) {
            place(entry.first,562+index*158,88,150,68); entry.first.textSizeOverride=22f
            entry.first.setOnClickListener { action(entry.second) }
        }
    }
    fun update(state:PhoneState) {
        phase.value=state.label
        caller.value=state.currentCaller
        other.value=if(state.multiCall || state.conference) "${if(state.conference)"Participant" else if(state.ringing)"Waiting" else "Held"}: ${state.otherCaller}" else ""
        val seconds=state.elapsedMillis/1000
        time.value=if(state.phase==5 || state.phase==7 || state.multiple && state.active) String.format(Locale.US,"%02d:%02d",seconds/60,seconds%60) else ""
        for((button,command) in listOf(answer to PhoneAction.ANSWER,audio to PhoneAction.AUDIO,mute to PhoneAction.MUTE,end to PhoneAction.END,
            swap to PhoneAction.SWAP,merge to PhoneAction.MERGE,current to PhoneAction.END_CURRENT,held to PhoneAction.END_HELD))button.actionAvailable=state.command(command)!=null
        for(button in listOf(swap,merge,current,held))button.visibility=if(state.multiple)VISIBLE else GONE
        swap.displayLabel=if(state.ringing)"ANSWER WAITING" else "SWAP"
        swap.contentDescription=if(state.ringing)"Answer waiting call" else "Swap current and held calls"
        held.displayLabel=if(state.ringing)"REJECT WAITING" else "END HELD"
        held.contentDescription=if(state.ringing)"Reject waiting call" else "End held call"
        mute.selectedState=state.muted==true
    }
    private fun place(view:View,x:Int,y:Int,w:Int,h:Int) { placements.add(Placement(view,x,y,w,h)); addView(view) }
    override fun onMeasure(widthSpec:Int,heightSpec:Int) {
        val w=MeasureSpec.getSize(widthSpec); val h=MeasureSpec.getSize(heightSpec); setMeasuredDimension(w,h); scale=w/1214f
        for(p in placements) p.view.measure(MeasureSpec.makeMeasureSpec((p.w*scale).toInt(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec((p.h*scale).toInt(),MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        for(p in placements) { val x=(p.x*scale).toInt(); val y=(p.y*scale).toInt(); p.view.layout(x,y,x+p.view.measuredWidth,y+p.view.measuredHeight) }
    }
    override fun onDraw(canvas:Canvas) {
        canvas.save(); canvas.scale(scale,scale)
        paint.color=CrownPalette.shadow; canvas.drawRect(0f,0f,1214f,164f,paint)
        paint.color=CrownPalette.background; canvas.drawRect(0f,0f,1206f,156f,paint)
        canvas.restore()
    }
}
