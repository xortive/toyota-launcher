package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView

/** The same Toyota sound layout for CAN amplifier tone controls and actual DSP bands. */
data class SoundTone(val id:Int,val label:String,val minimum:Int,val maximum:Int,val neutral:Int,val value:Int?)
class SoundSettingsLayout(private val context:Context,private val surface:CrownSurface,private val fonts:CrownFonts,
    reset:()->Unit,private val setTone:(Int,Int)->Unit,private val setField:(Int,Int)->Unit,
    private val showTones:Boolean=true,private val showField:Boolean=true,
    resetLabel:String="Reset",resetDescription:String="Reset tone and center sound field") {
    private val bank=ToneBank(context,fonts,setTone,if(showField)552 else 1148)
    private val field=FieldGraph(context)
    private var balance:Int?=null
    private var fade:Int?=null
    private var maximum=14
    private var writable=false
    private fun button(label:String,x:Int,y:Int,w:Int,h:Int,description:String=label,click:()->Unit):CrownButton {
        val b=CrownButton(context,fonts,w,h,label,description=description).apply { textSizeOverride=37.8f }
        surface.place(b,x,y,w+8,h+8); b.setOnClickListener { click() }; return b
    }
    private val resetButton=button(resetLabel,66,184,200,56,description=resetDescription,click=reset)
    private val fieldOffset=if(showTones) 0 else -304
    private val front=button("FRONT",856+fieldOffset,188,178,64) { step(0,-1) }
    private val rear=button("REAR",856+fieldOffset,508,178,64) { step(0,1) }
    private val left=button("L",668+fieldOffset,348,90,64,description="Move sound left") { step(-1,0) }
    private val right=button("R",1140+fieldOffset,348,74,64,description="Move sound right") { step(1,0) }
    init {
        val scroll=HorizontalScrollView(context).apply {
            CrownControlStyle.scroll(this)
            overScrollMode=View.OVER_SCROLL_NEVER; clipChildren=true; clipToPadding=true
            addView(bank)
        }
        val viewport=CrownScrollViewport(context,scroll,horizontal=true)
        if(showTones) surface.place(viewport,66,244,if(showField) 552 else 1148,330)
        surface.place(field,770+fieldOffset,265,350,230)
        field.visibility=if(showField) View.VISIBLE else View.GONE
        listOf(front,rear,left,right).forEach { it.actionAvailable=false }
    }
    private fun step(dx:Int,dy:Int) {
        val x=balance ?: return; val y=fade ?: return
        if(writable) setField((x+dx).coerceIn(0,maximum),(y+dy).coerceIn(0,maximum))
    }
    fun update(tones:List<SoundTone>,ready:Boolean,balance:Int?,fade:Int?,maximum:Int) {
        this.balance=balance; this.fade=fade; this.maximum=maximum; writable=ready
        bank.update(tones,ready)
        resetButton.actionAvailable=ready && (tones.any { it.value!=null } || balance!=null && fade!=null)
        val fieldReady=showField && ready && balance!=null && fade!=null
        left.actionAvailable=fieldReady && balance!!>0; right.actionAvailable=fieldReady && balance!!<maximum
        front.actionAvailable=fieldReady && fade!!>0; rear.actionAvailable=fieldReady && fade!!<maximum
        field.update(balance,fade,maximum)
    }
}
private class FieldGraph(context:Context):DesignView(context,350f,244f) {
    private var balance:Int?=null; private var fade:Int?=null; private var maximum=14
    fun update(x:Int?,y:Int?,max:Int) { balance=x; fade=y; maximum=max; invalidate() }
    override fun onDraw(canvas:Canvas) {
        start(canvas); paint.shader=null; paint.style=Paint.Style.FILL; paint.color=CrownPalette.yellow
        canvas.drawRect(0f,120f,350f,124f,paint); canvas.drawRect(173f,0f,177f,244f,paint)
        val x=balance; val y=fade
        if(x!=null && y!=null) {
            val px=8f+x.toFloat()/maximum*334f; val py=8f+y.toFloat()/maximum*228f
            paint.color=CrownPalette.shadow; canvas.drawRect(px-11,py-11,px+17,py+17,paint)
            paint.color=CrownPalette.cream; canvas.drawRect(px-11,py-11,px+11,py+11,paint)
        }
        canvas.restore()
    }
}
private class ToneBank(context:Context,private val fonts:CrownFonts,private val set:(Int,Int)->Unit,private val viewportWidth:Int):ViewGroup(context) {
    private var signature=emptyList<Int>()
    private var columns=emptyList<ToneColumn>()
    fun update(tones:List<SoundTone>,ready:Boolean) {
        if(tones.map { it.id }!=signature) {
            signature=tones.map { it.id }; removeAllViews()
            columns=tones.map { ToneColumn(context,fonts,set).also(::addView) }; requestLayout()
        }
        columns.zip(tones).forEach { (column,tone)->column.update(tone,ready) }
    }
    override fun onMeasure(w:Int,h:Int) {
        val height=MeasureSpec.getSize(h).takeIf { it>0 } ?: 370
        val visibleColumns=columns.size.coerceIn(1,7)
        val columnWidth=minOf(184f,viewportWidth.toFloat()/visibleColumns).toInt()
        setMeasuredDimension(maxOf(viewportWidth,columns.size*columnWidth),height)
        columns.forEach { it.measure(MeasureSpec.makeMeasureSpec(columnWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY)) }
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        columns.forEachIndexed { i,v -> v.layout(i*v.measuredWidth,0,(i+1)*v.measuredWidth,measuredHeight) }
    }
}
private class ToneColumn(context:Context,fonts:CrownFonts,private val set:(Int,Int)->Unit):ViewGroup(context) {
    private var tone:SoundTone?=null
    private val title=CrownLabel(context,fonts,168,46,"",34f,align=Paint.Align.CENTER).apply { preserveTextAspect=true }
    private val gauge=ToneGauge(context)
    private val plus=CrownButton(context,fonts,110,64,"+",description="Increase tone").apply { preserveTextAspect=true }
    private val minus=CrownButton(context,fonts,110,64,"−",description="Decrease tone").apply { preserveTextAspect=true }
    init {
        listOf(title,plus,gauge,minus).forEach(::addView)
        plus.setOnClickListener { tone?.let { t->t.value?.let { set(t.id,(it+1).coerceAtMost(t.maximum)) } } }
        minus.setOnClickListener { tone?.let { t->t.value?.let { set(t.id,(it-1).coerceAtLeast(t.minimum)) } } }
    }
    fun update(t:SoundTone,ready:Boolean) {
        tone=t; title.value=t.label; gauge.tone=t
        plus.contentDescription="Increase ${t.label}"; minus.contentDescription="Decrease ${t.label}"
        plus.actionAvailable=ready && t.value!=null && t.value<t.maximum
        minus.actionAvailable=ready && t.value!=null && t.value>t.minimum
    }
    private val bounds=listOf(intArrayOf(0,0,168,46),intArrayOf(29,52,118,72),intArrayOf(29,136,118,144),intArrayOf(29,292,118,72))
    override fun onMeasure(w:Int,h:Int) {
        setMeasuredDimension(MeasureSpec.getSize(w),MeasureSpec.getSize(h))
        for(i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec((bounds[i][2]*measuredWidth/184f).toInt(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec((bounds[i][3]*measuredHeight/370f).toInt(),MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        for(i in 0 until childCount) { val v=getChildAt(i); val x=(bounds[i][0]*width/184f).toInt(); val y=(bounds[i][1]*height/370f).toInt(); v.layout(x,y,x+v.measuredWidth,y+v.measuredHeight) }
    }
}
private class ToneGauge(context:Context):DesignView(context,118f,144f) {
    var tone:SoundTone?=null
        set(value) { field=value; invalidate() }
    override fun onDraw(canvas:Canvas) {
        start(canvas); paint.shader=null; paint.style=Paint.Style.FILL
        val t=tone
        paint.color=CrownPalette.shadow; canvas.drawRect(49f,4f,69f,140f,paint)
        paint.color=CrownPalette.cream; canvas.drawRect(25f,71f,93f,73f,paint)
        if(t?.value!=null) {
            val y=136f-(t.value-t.minimum).toFloat()/(t.maximum-t.minimum)*128f
            paint.color=CrownPalette.shadow; canvas.drawRect(32f,y-3,94f,y+9,paint)
            paint.color=CrownPalette.yellow; canvas.drawRect(26f,y-5,88f,y+1,paint)
        }
        canvas.restore()
    }
}

/** The Toyota amplifier byte is attenuation: 0 is the loud end, 127 the quiet end. */
class AmplifierVolumeBar(context:Context):DesignView(context,324f,72f) {
    var value:Int?=null
        set(v) {
            field=v
            contentDescription=if(v==null) "Amplifier volume unavailable" else "Amplifier volume ${((127-v).coerceIn(0,127)*100/127)} percent"
            invalidate()
        }
    override fun onDraw(canvas:Canvas) {
        start(canvas); paint.shader=null; paint.style=Paint.Style.FILL
        val filled=value?.let { (127-it).coerceIn(0,127)*308f/127 } ?: 0f
        repeat(23) { i ->
            val x=8f+i*(308f/23)
            paint.color=CrownPalette.shadow
            canvas.drawRect(x,22f,x+10f,50f,paint)
            val amount=(filled-i*(308f/23)).coerceIn(0f,10f)
            if(amount>0f) { paint.color=CrownPalette.yellow; canvas.drawRect(x,22f,x+amount,50f,paint) }
        }
        canvas.restore()
    }
}
