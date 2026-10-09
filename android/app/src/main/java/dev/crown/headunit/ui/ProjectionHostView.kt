package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.FrameLayout
import android.widget.TextView
import dev.crown.headunit.projection.ProjectionService

/** Video is decoded at its negotiated size; layout scaling preserves the whole projection. */
class ProjectionHostView(context:Context):FrameLayout(context),SurfaceHolder.Callback {
    private val main=Handler(Looper.getMainLooper())
    private val surface=SurfaceView(context)
    private val message=TextView(context).apply { textSize=24f; setTextColor(CrownPalette.cream); gravity=Gravity.CENTER; typeface=CrownFonts(context).light }
    private var owner:ProjectionService?=null
    private var attachedSurface:Surface?=null
    private val observer:(String,Int)->Unit={ _,state ->
        message.text=if(state==0) "Connect your phone to start projection" else "Connecting to your phone…"
        message.visibility=if(state==4) View.GONE else View.VISIBLE
    }
    private val connect=object:Runnable {
        override fun run() {
            val service=ProjectionService.instance
            if(service!=null) {
                owner=service; service.observe(observer)
                if(surface.holder.surface.isValid) { attachedSurface=surface.holder.surface; service.attach(attachedSurface) }
            } else main.postDelayed(this,100)
        }
    }
    init {
        setBackgroundColor(Color.BLACK)
        addView(surface,LayoutParams(-1,-1)); surface.holder.setFixedSize(1280,632); surface.holder.addCallback(this)
        addView(message,LayoutParams(-1,-1))
        surface.setOnTouchListener { view,motion ->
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
        if(ProjectionService.stockDisabled(context)) { ProjectionService.start(context); main.post(connect) }
        else message.text="Phone connection needs setup."
    }
    override fun onDetachedFromWindow() {
        main.removeCallbacksAndMessages(null); owner?.unobserve(observer)
        attachedSurface?.let { owner?.detach(it) }; owner=null; attachedSurface=null
        super.onDetachedFromWindow()
    }
    override fun surfaceCreated(holder:SurfaceHolder) { attachedSurface=holder.surface; owner?.attach(holder.surface) }
    override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int) {}
    override fun surfaceDestroyed(holder:SurfaceHolder) { owner?.detach(holder.surface); attachedSurface=null }
}
