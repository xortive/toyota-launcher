package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.FrameLayout
import dev.crown.headunit.projection.ProjectionService
import dev.crown.headunit.projection.ProjectionState
import dev.crown.headunit.projection.ProjectionPhase

/** Video is decoded at its negotiated size; layout scaling preserves the whole projection. */
class ProjectionHostView(context:Context,private val preview:Boolean=false):FrameLayout(context),SurfaceHolder.Callback {
    private val main=Handler(Looper.getMainLooper())
    private val surface=SurfaceView(context)
    private val message=ProjectionConnectionView(context)
    private val notice=android.widget.TextView(context).apply {
        typeface=CrownFonts(context).light;setTextColor(CrownPalette.cream)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,24f);maxLines=3
        ellipsize=android.text.TextUtils.TruncateAt.END;gravity=Gravity.CENTER_VERTICAL
        background=CrownControlStyle.field();setPadding(24,8,24,8);visibility=View.GONE
        setOnTouchListener { _,_ -> true }
    }
    private var owner:ProjectionService?=null
    private val retry=CrownButton(context,CrownFonts(context),260,76,"RETRY")
    private var previewState=ProjectionState(phase=ProjectionPhase.PREPARING_RECEIVER)
    private fun surfaceLayout() {
        if(height<=0)return
        val auto=owner?.androidAutoActive==true || preview && previewState.transport.auto
        val layoutHeight=if(auto)(height*720f/632).toInt() else height
        val margin=if(auto)(-height*44f/632).toInt() else 0
        val current=surface.layoutParams as LayoutParams
        if(current.height!=layoutHeight || current.topMargin!=margin) {
            surface.holder.setFixedSize(1280,if(auto)720 else 632)
            surface.layoutParams=LayoutParams(-1,layoutHeight).apply { topMargin=margin }
        }
    }
    private var attachedSurface:Surface?=null
    private val observer:(ProjectionState)->Unit={ value -> renderState(value) }
    fun renderState(value:ProjectionState) {
        previewState=value; surfaceLayout()
        val heading=if(value.phoneMessage!=null && value.phase in setOf(ProjectionPhase.WAITING_FOR_PHONE,ProjectionPhase.PREPARING_WIFI,ProjectionPhase.NEGOTIATING)) "CHECK PHONE" else when(value.phase) {
            ProjectionPhase.IDLE -> "LINK PHONE"
            ProjectionPhase.FAILED -> "CONNECTION FAILED"
            ProjectionPhase.RETRYING -> "RETRYING"
            ProjectionPhase.STOPPING -> "DISCONNECTING"
            ProjectionPhase.WAITING_FOR_PHONE -> "WAITING FOR PHONE"
            else -> "CONNECTING"
        }
        message.update(heading,value.message)
        message.visibility=if(value.connected)View.GONE else View.VISIBLE
        notice.text=value.phoneMessage.orEmpty().take(512)
        notice.visibility=if(value.connected && !value.phoneMessage.isNullOrBlank())View.VISIBLE else View.GONE
        retry.visibility=if(value.phase==ProjectionPhase.FAILED && value.failure?.retryAllowed!=false)View.VISIBLE else View.GONE
    }
    private val availability:(ProjectionService?)->Unit={ service ->
        owner?.unobserveStatus(observer); owner=service
        if(service!=null) {
            service.observeStatus(observer)
            if(surface.holder.surface.isValid) { attachedSurface=surface.holder.surface; service.attach(attachedSurface) }
        }
    }
    init {
        setBackgroundColor(CrownPalette.background)
        addView(surface,LayoutParams(-1,-1)); surface.holder.setFixedSize(1280,632); surface.holder.addCallback(this)
        addView(message,LayoutParams(-1,-1))
        addView(notice,LayoutParams(-1,96,Gravity.TOP))
        addView(retry,LayoutParams(268,84,Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply { bottomMargin=64 })
        retry.visibility=View.GONE
        retry.setOnClickListener {
            if(preview)renderState(ProjectionState(previewState.attempt+1,previewState.transport,ProjectionPhase.PREPARING_RECEIVER))
            else if(!dev.crown.headunit.media.MediaRepository.get(context).policy.calling) {
                dev.crown.headunit.media.MediaRepository.get(context).select(dev.crown.headunit.media.AudioSource.CARPLAY)
                owner?.requestConnection()
            }
        }
        surface.setOnTouchListener { view,motion ->
            if(owner?.androidAutoActive==true) {
                val copy=MotionEvent.obtain(motion)
                copy.transform(android.graphics.Matrix().apply { setScale(1280f/view.width,720f/view.height) })
                owner?.androidAutoTouch(copy); copy.recycle()
                return@setOnTouchListener true
            }
            when(motion.actionMasked) {
                MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                    val down=motion.actionMasked!=MotionEvent.ACTION_UP && motion.actionMasked!=MotionEvent.ACTION_CANCEL
                    owner?.touch((motion.x*1280/view.width).toInt(),(motion.y*632/view.height).toInt(),down)
                }
            }
            true
        }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if(preview) { renderState(previewState); return }
        if(ProjectionService.stockDisabled(context)) { ProjectionService.observeAvailability(availability); ProjectionService.start(context) }
        else message.update("LINK PHONE","Phone connection needs setup")
    }
    override fun onDetachedFromWindow() {
        main.removeCallbacksAndMessages(null); ProjectionService.unobserveAvailability(availability); owner?.unobserveStatus(observer)
        attachedSurface?.let { owner?.detach(it) }; owner=null; attachedSurface=null
        super.onDetachedFromWindow()
    }
    override fun surfaceCreated(holder:SurfaceHolder) { attachedSurface=holder.surface; owner?.attach(holder.surface) }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) { super.onSizeChanged(w,h,oldw,oldh); surfaceLayout() }
    override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int) {}
    override fun surfaceDestroyed(holder:SurfaceHolder) { owner?.detach(holder.surface); attachedSurface=null }
}

/** Same 720p typography, palette and stripe spacing as the rest of the launcher. */
private class ProjectionConnectionView(context:Context):DesignView(context,1280f,632f) {
    private val fonts=CrownFonts(context)
    private var heading="CONNECTING"
    private var detail="Connecting to your phone"
    init { preserveTextAspect=true; importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES; update(heading,detail) }
    fun update(title:String,subtitle:String) {
        heading=title; detail=subtitle; contentDescription="$title. $subtitle"; invalidate()
    }
    override fun onDraw(canvas:Canvas) {
        start(canvas)
        canvas.drawColor(CrownPalette.background)
        paint.color=android.graphics.Color.argb(18,172,198,194)
        var y=33f
        while(y<599f) { canvas.drawRect(33f,y,1247f,minOf(y+4f,599f),paint); y+=12f }
        icon(canvas,dev.crown.headunit.R.drawable.climate_smartphone,600f,202f,80,CrownPalette.cream)
        paint.color=CrownPalette.cream
        paint.typeface=fonts.bold; paint.textSize=44f; paint.textAlign=Paint.Align.CENTER
        val metrics=paint.fontMetrics
        val baseline=330f-(metrics.ascent+metrics.descent)/2
        paint.shader=LinearGradient(0f,baseline-44f,0f,baseline,
            intArrayOf(android.graphics.Color.rgb(255,248,198),android.graphics.Color.rgb(255,240,166),android.graphics.Color.rgb(231,195,79),android.graphics.Color.rgb(184,139,34)),
            floatArrayOf(0f,.35f,.72f,1f),Shader.TileMode.CLAMP)
        canvas.drawText(heading,640f,baseline,paint); paint.shader=null
        paint.typeface=fonts.light; paint.textSize=30f
        val lines=mutableListOf<String>()
        var line=""
        detail.split(' ').forEach { word ->
            val next=if(line.isBlank())word else "$line $word"
            if(paint.measureText(next)>1140f && line.isNotBlank()) { lines.add(line); line=word } else line=next
        }
        if(line.isNotBlank())lines.add(line)
        lines.take(2).forEachIndexed { index,value -> text(canvas,value,640f,396f+index*38f,30f,fonts.light,CrownPalette.cream) }
        canvas.restore()
    }
}
