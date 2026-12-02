package dev.crown.headunit.ui

import android.content.Context
import android.graphics.*
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import dev.crown.headunit.R
import dev.crown.headunit.model.TemperatureDisplay
import dev.crown.headunit.model.TemperatureUnit

object CrownPalette {
    val background = Color.rgb(20,42,45)
    val cream = Color.rgb(243,229,190)
    val yellow = Color.rgb(255,227,79)
    val shadow = Color.rgb(7,20,23)
    val selectedTop = Color.rgb(148,207,128)
    val selectedBottom = Color.rgb(117,183,104)
    val selectedInk = Color.rgb(22,43,29)
}
class CrownFonts(context: Context) {
    val light: Typeface = context.resources.getFont(R.font.noto_sans_jp_light)
    val bold: Typeface = context.resources.getFont(R.font.noto_sans_jp_bold)
    val mono: Typeface = context.resources.getFont(R.font.crown_mono_light)
    // Noto Sans JP's ASCII digits all advance 535 units; punctuation stays proportional.
    val tabular: Typeface = light
}

/** A uniformly scaled 1280×720 native ViewGroup; child controls remain native focus/touch targets. */
class CrownSurface(context: Context, private val hasHeader:Boolean = true) : ViewGroup(context) {
    private data class Placement(val view: View, val x: Float, val y: Float, val w: Float, val h: Float)
    private val placements = mutableListOf<Placement>()
    private val paint = Paint()
    private var scale = 1f
    private var dx = 0f
    private var dy = 0f
    init { setWillNotDraw(false); clipChildren = false; clipToPadding = false }
    fun place(view: View, x: Int, y: Int, w: Int, h: Int) {
        placements.add(Placement(view,x.toFloat(),y.toFloat(),w.toFloat(),h.toFloat()))
        addView(view)
    }
    fun moveClimateStrip(y:Int,h:Int) {
        val p=placements.lastOrNull { it.view is ClimateStripView } ?: return
        val index=placements.indexOf(p)
        placements[index]=p.copy(y=y.toFloat(),h=h.toFloat())
        requestLayout()
    }
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w=MeasureSpec.getSize(widthSpec); val h=MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(w,h)
        scale=minOf(w/1280f,h/720f)
        dx=(w-1280f*scale)/2; dy=(h-720f*scale)/2
        for (p in placements) p.view.measure(MeasureSpec.makeMeasureSpec((p.w*scale).toInt(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec((p.h*scale).toInt(),MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (p in placements) {
            val x=(dx+p.x*scale).toInt(); val y=(dy+p.y*scale).toInt()
            p.view.layout(x,y,x+p.view.measuredWidth,y+p.view.measuredHeight)
        }
    }
    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(CrownPalette.background)
        canvas.save(); canvas.translate(dx,dy); canvas.scale(scale,scale)
        paint.color=Color.argb(18,172,198,194)
        // Identical to the HTML: 4px stripes every 12px, 33px side and bottom insets.
        val stripeTop=if(hasHeader) 90f else 33f
        canvas.save(); canvas.clipRect(33f,stripeTop,1247f,687f)
        // CSS repeats from the top of its background image.
        var y=stripeTop
        while (y<687f) { canvas.drawRect(33f,y,1247f,y+4f,paint); y+=12f }
        canvas.restore(); canvas.restore()
    }
}

open class DesignView(context: Context, protected val designWidth: Float, protected val designHeight: Float) : View(context) {
    var preserveTextAspect=false
    protected val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val metrics=Paint.FontMetrics()
    private val icons=android.util.SparseArray<android.graphics.drawable.Drawable>()
    protected fun start(canvas: Canvas) { canvas.save(); canvas.scale(width/designWidth,height/designHeight) }
    protected fun text(canvas: Canvas, label: String, x: Float, y: Float, size: Float, font: Typeface, color: Int, align: Paint.Align = Paint.Align.CENTER) {
        paint.shader=null; paint.style=Paint.Style.FILL; paint.color=color; paint.typeface=font; paint.textSize=size; paint.textAlign=align
        paint.getFontMetrics(metrics)
        val centerBaseline=y-(metrics.ascent+metrics.descent)/2
        canvas.save()
        if(preserveTextAspect) {
            val sx=width/designWidth; val sy=height/designHeight
            val scale=minOf(sx,sy)
            canvas.translate(x,centerBaseline); canvas.scale(scale/sx,scale/sy)
            canvas.drawText(label,0f,0f,paint)
        } else canvas.drawText(label,x,centerBaseline,paint)
        canvas.restore()
    }
    protected fun icon(canvas: Canvas, resource: Int, x: Float, y: Float, size: Int, color: Int) {
        val drawable=icons[resource] ?: context.getDrawable(resource)!!.mutate().also { icons.put(resource,it) }
        val ratio=drawable.intrinsicWidth.toFloat()/drawable.intrinsicHeight
        val w=if(ratio>=1f) size.toFloat() else size*ratio
        val h=if(ratio>=1f) size/ratio else size.toFloat()
        val left=x+(size-w)/2; val top=y+(size-h)/2
        drawable.setTint(color); drawable.setBounds(left.toInt(),top.toInt(),(left+w).toInt(),(top+h).toInt()); drawable.draw(canvas)
    }
}

class CrownButton(context: Context, private val fonts: CrownFonts, w: Int, h: Int,
                  private val label: String = "", private val iconId: Int? = null,
                  private val indicator: Boolean = false, private val flat: Boolean = false,
                  description: String = label) : DesignView(context,w.toFloat()+8,h.toFloat()+8) {
    private val faceW=w.toFloat(); private val faceH=h.toFloat()
    private val normalShader=LinearGradient(0f,0f,0f,faceH,Color.rgb(62,88,91),Color.rgb(10,24,28),Shader.TileMode.CLAMP)
    private val selectedShader=LinearGradient(0f,0f,0f,faceH,CrownPalette.selectedTop,CrownPalette.selectedBottom,Shader.TileMode.CLAMP)
    // Climate feedback reassigns these on every vehicle callback; redraw only on real changes.
    var textSizeOverride:Float? = null
        set(value) { if(field!=value) { field=value; invalidate() } }
    var selectedState: Boolean = false
        set(value) { if(field!=value) { field=value; isSelected=value; invalidate() } }
    var pendingState:Boolean=false
        set(value) { if(field!=value) { field=value; invalidate() } }
    var displayLabel: String = label
        set(value) { if(field!=value) { field=value; invalidate() } }
    var ellipsizeLabel=false
    var detailLabel: String? = null
        set(value) { if(field!=value) { field=value; invalidate() } }
    var displayIcon: Int? = iconId
        set(value) { if(field!=value) { field=value; invalidate() } }
    init { isClickable=true; isFocusable=true; contentDescription=description }
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className="android.widget.Button"
        if (indicator) { info.isCheckable=true; info.isChecked=selectedState }
    }
    override fun onDraw(canvas: Canvas) {
        start(canvas)
        val selected=selectedState && !indicator
        val ink=if (selected) CrownPalette.selectedInk else CrownPalette.cream
        if (!flat) {
            val shadow=if (isPressed) 4f else 8f
            paint.color=CrownPalette.shadow; paint.shader=null; paint.style=Paint.Style.FILL
            canvas.drawRoundRect(shadow,shadow,faceW+shadow,faceH+shadow,5f,5f,paint)
            paint.shader=if(selected) selectedShader else normalShader
            canvas.drawRoundRect(0f,0f,faceW,faceH,5f,5f,paint)
            paint.shader=null; paint.style=Paint.Style.STROKE; paint.strokeWidth=2f; paint.color=if(selected) Color.rgb(220,230,198) else Color.rgb(221,223,189)
            canvas.drawRoundRect(1f,1f,faceW-1f,faceH-1f,5f,5f,paint); paint.style=Paint.Style.FILL
            if (indicator) {
                paint.color=if(selectedState) CrownPalette.yellow else Color.rgb(32,54,57)
                canvas.drawRoundRect(7f,7f,faceW-7f,17f,2f,2f,paint)
            }
        }
        val currentIcon=displayIcon
        if (currentIcon!=null) {
            val ordinarySize=when(currentIcon) { R.drawable.climate_temperature_up, R.drawable.climate_temperature_down -> 60; R.drawable.climate_smartphone -> 48; else -> if(flat) minOf(faceW,faceH).toInt() else minOf(100f,faceH-8f).toInt() }
            val size=if(pendingState)minOf(ordinarySize,(faceH-28f).toInt()) else ordinarySize
            icon(canvas,currentIcon,(faceW-size)/2,if(pendingState)4f else (faceH-size)/2,size,ink)
        } else {
            val size=textSizeOverride ?: minOf(faceH*.52f,if(flat) 24f else if(displayLabel.length>6) 28f else if(displayLabel.length>4 && displayLabel!="A / C") 36f else 56f)
            val detail=detailLabel?.takeIf { it.isNotBlank() }
            val x=faceW/2; val y=if(detail!=null) faceH*.36f else faceH/2+(if(indicator) 6f else 0f)
            val title=displayLabel.uppercase(java.util.Locale.ROOT)
            paint.typeface=fonts.light; paint.textSize=size
            // Fit genuinely long labels uniformly; never squash glyphs horizontally.
            val fittedSize=if(textSizeOverride!=null && !ellipsizeLabel) size*minOf(1f,(faceW-8f)/paint.measureText(title).coerceAtLeast(1f)) else size
            val shownTitle=if(ellipsizeLabel) android.text.TextUtils.ellipsize(title,android.text.TextPaint(paint),faceW-32f,android.text.TextUtils.TruncateAt.END).toString() else title
            text(canvas,shownTitle,x,y,fittedSize,fonts.light,ink)
            if(detail!=null) text(canvas,detail,x,faceH*.72f,22f,fonts.light,ink)
        }
        if(pendingState)text(canvas,"CHANGING",faceW/2,faceH-10f,if(faceH<80)12f else 16f,fonts.light,CrownPalette.yellow)
        if (isFocused || pendingState) {
            paint.style=Paint.Style.STROKE; paint.color=CrownPalette.yellow; paint.strokeWidth=3f
            canvas.drawRoundRect(4f,4f,faceW-4f,faceH-4f,5f,5f,paint); paint.style=Paint.Style.FILL
        }
        canvas.restore()
    }
}
/** Center the complete ambient readout, with proportional units snug against tabular digits. */
class AmbientReadout(context:Context,private val fonts:CrownFonts,w:Int,h:Int,private val size:Float=44f):DesignView(context,w.toFloat(),h.toFloat()) {
    var dropShadow=false
    var celsius:Double?=null
        set(value) { field=value; contentDescription="Outside temperature ${TemperatureDisplay.ambient(value,TemperatureDisplay.unit(context))} degrees ${TemperatureDisplay.unit(context).name.lowercase()}"; invalidate() }
    override fun onDraw(canvas:Canvas) {
        start(canvas)
        if(dropShadow) paint.setShadowLayer(.01f,4f,4f,CrownPalette.shadow)
        val unit=TemperatureDisplay.unit(context)
        val digits=TemperatureDisplay.ambient(celsius,unit)
        val units=if(unit==TemperatureUnit.FAHRENHEIT) "°F" else "°C"
        paint.shader=null; paint.style=Paint.Style.FILL; paint.color=CrownPalette.cream
        paint.textAlign=Paint.Align.LEFT; paint.textSize=size; paint.typeface=fonts.tabular
        val digitsWidth=paint.measureText(digits)
        val metrics=paint.fontMetrics
        val baseline=designHeight/2-(metrics.ascent+metrics.descent)/2
        paint.typeface=fonts.light
        val unitsWidth=paint.measureText(units)
        val left=(designWidth-digitsWidth-4f-unitsWidth)/2
        paint.typeface=fonts.tabular; canvas.drawText(digits,left,baseline,paint)
        paint.typeface=fonts.light; canvas.drawText(units,left+digitsWidth+4f,baseline,paint)
        paint.clearShadowLayer()
        canvas.restore()
    }
}
class TemperatureReadout(context: Context, private val fonts: CrownFonts) : DesignView(context,264f,114f) {
    init { preserveTextAspect=true }
    var value="—"
        set(v) { field=v; contentDescription="Temperature $v"; invalidate() }
    override fun onDraw(canvas: Canvas) {
        start(canvas); paint.style=Paint.Style.FILL; paint.color=CrownPalette.shadow
        canvas.drawRect(0f,0f,260f,110f,paint)
        canvas.drawRect(6f,6f,264f,114f,paint)
        paint.color=Color.rgb(25,45,48); canvas.drawRect(2f,2f,258f,108f,paint)
        text(canvas,"TEMP",12f,55f,26f,fonts.light,Color.rgb(255,230,181),Paint.Align.LEFT)
        text(canvas,value,248f,55f,64f,fonts.tabular,Color.rgb(255,230,181),Paint.Align.RIGHT)
        canvas.restore()
    }
}
class CrownLabel(context: Context, private val fonts: CrownFonts, w: Int, h: Int, initial: String,
                 private val fontSize: Float=26f, private val numeric: Boolean=false,
                 private val gradient: Boolean=false, private val align: Paint.Align=Paint.Align.LEFT) : DesignView(context,w.toFloat(),h.toFloat()) {
    private val titlePaint=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=fonts.bold; textSize=fontSize }
    private val titleMetrics=titlePaint.fontMetrics
    private val titleBaseline=designHeight/2-(titleMetrics.ascent+titleMetrics.descent)/2
    private val titleShader=LinearGradient(0f,titleBaseline-fontSize,0f,titleBaseline,intArrayOf(Color.rgb(255,248,198),Color.rgb(255,240,166),Color.rgb(231,195,79),Color.rgb(184,139,34)),floatArrayOf(0f,.35f,.72f,1f),Shader.TileMode.CLAMP)
    var dropShadow=false
    var ellipsize=false
    var value=initial
        set(v) { field=v; contentDescription=v; invalidate() }
    init { contentDescription=initial; importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES }
    override fun onDraw(canvas: Canvas) {
        start(canvas)
        if(dropShadow) paint.setShadowLayer(.01f,4f,4f,CrownPalette.shadow)
        val font=if(gradient) fonts.bold else if(numeric) fonts.tabular else fonts.light
        val x=when(align) { Paint.Align.CENTER -> designWidth/2; Paint.Align.RIGHT -> designWidth; else -> 0f }
        val display=if(ellipsize) android.text.TextUtils.ellipsize(value,android.text.TextPaint().apply { typeface=font; textSize=fontSize },designWidth,android.text.TextUtils.TruncateAt.END).toString() else value
        if (gradient) {
            paint.typeface=font; paint.textSize=fontSize; paint.textAlign=align; paint.style=Paint.Style.FILL
            val baseline=titleBaseline
            paint.shader=titleShader
            canvas.drawText(display,x,baseline,paint); paint.shader=null
        } else text(canvas,display,x,designHeight/2,fontSize,font,CrownPalette.cream,align)
        paint.clearShadowLayer()
        canvas.restore()
    }
}
class FanDivider(context: Context) : DesignView(context,920f,50f) {
    override fun onDraw(canvas: Canvas) {
        start(canvas); paint.color=CrownPalette.cream
        canvas.drawRect(0f,24f,416.5f,26f,paint); canvas.drawRect(503.5f,24f,920f,26f,paint)
        icon(canvas,R.drawable.climate_fan,436.5f,1.5f,47,CrownPalette.cream); canvas.restore()
    }
}
