package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ListView
import android.widget.ScrollView

/** A fixed, chunky rail outside the content. Native views still handle content drag/fling. */
class CrownScrollViewport(context:Context,private val content:View,private val horizontal:Boolean=false):FrameLayout(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val changed=ViewTreeObserver.OnScrollChangedListener { invalidate() }
    private var dragging=false
    private var grab=0f
    init {
        clipChildren=true; clipToPadding=true
        CrownControlStyle.scroll(content)
        if(horizontal) content.setPadding(content.paddingLeft,content.paddingTop,content.paddingRight,content.paddingBottom+36)
        else content.setPadding(content.paddingLeft,content.paddingTop,content.paddingRight+36,content.paddingBottom)
        addView(content,LayoutParams(-1,-1))
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); viewTreeObserver.addOnScrollChangedListener(changed) }
    override fun onDetachedFromWindow() { if(viewTreeObserver.isAlive) viewTreeObserver.removeOnScrollChangedListener(changed); super.onDetachedFromWindow() }
    private fun stride(list:ListView)=(list.getChildAt(0)?.height ?: 132)+list.dividerHeight
    private fun metrics():Pair<Int,Int> = when(content) {
        is ScrollView -> (content.getChildAt(0)?.height ?: 0)+content.paddingTop+content.paddingBottom to content.scrollY
        is HorizontalScrollView -> (content.getChildAt(0)?.width ?: 0)+content.paddingLeft+content.paddingRight to content.scrollX
        is ListView -> {
            val step=stride(content)
            content.count*step-content.dividerHeight+content.paddingTop+content.paddingBottom to
                (content.firstVisiblePosition*step+content.paddingTop-(content.getChildAt(0)?.top ?: content.paddingTop)).coerceAtLeast(0)
        }
        else -> 0 to 0
    }
    private fun geometry():Triple<Float,Float,Float>? {
        val (range,offset)=metrics();val extent=if(horizontal) width else height
        if(range<=extent || extent<=24) return null
        val track=extent-24f
        val thumb=(track*extent/range).coerceIn(minOf(64f,track),track)
        val start=12f+(track-thumb)*(offset.toFloat()/(range-extent)).coerceIn(0f,1f)
        return Triple(start,thumb,track)
    }
    override fun dispatchDraw(canvas:Canvas) {
        val save=canvas.save(); canvas.clipRect(0,0,width,height); super.dispatchDraw(canvas)
        geometry()?.let { (start,thumb,_) ->
            val edge=if(horizontal) height.toFloat() else width.toFloat()
            val length=if(horizontal) width.toFloat() else height.toFloat()
            // Square edges and hard shadows keep the rail legible at 720p.
            paint.style=Paint.Style.FILL;paint.color=CrownPalette.shadow
            rect(canvas,edge-32f,8f,edge-4f,length-8f,paint)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=2f;paint.color=Color.rgb(67,92,94)
            rect(canvas,edge-31f,9f,edge-5f,length-9f,paint)
            paint.style=Paint.Style.FILL;paint.color=Color.rgb(2,9,11)
            rect(canvas,edge-28f,start+2f,edge-8f,start+thumb+2f,paint)
            paint.color=CrownPalette.cream
            if(horizontal) canvas.drawRoundRect(start,edge-30f,start+thumb,edge-10f,2f,2f,paint)
            else canvas.drawRoundRect(edge-30f,start,edge-10f,start+thumb,2f,2f,paint)
        }
        canvas.restoreToCount(save)
    }
    private fun rect(canvas:Canvas,left:Float,top:Float,right:Float,bottom:Float,paint:Paint) {
        if(horizontal) canvas.drawRect(top,left,bottom,right,paint) else canvas.drawRect(left,top,right,bottom,paint)
    }
    private fun onRail(e:MotionEvent)=if(horizontal) e.y>=height-36 else e.x>=width-36
    private fun coordinate(e:MotionEvent)=if(horizontal) e.x else e.y
    override fun onInterceptTouchEvent(e:MotionEvent):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN && onRail(e) && geometry()!=null) {
            val (start,thumb,_)=geometry()!!; val position=coordinate(e)
            grab=if(position in start..start+thumb) position-start else thumb/2
            dragging=true;parent?.requestDisallowInterceptTouchEvent(true);return true
        }
        return super.onInterceptTouchEvent(e)
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!dragging) return super.onTouchEvent(e)
        if(e.actionMasked==MotionEvent.ACTION_DOWN || e.actionMasked==MotionEvent.ACTION_MOVE) {
            geometry()?.let { (_,thumb,track) ->
                val (range,_)=metrics();val extent=if(horizontal) width else height
                val fraction=((coordinate(e)-grab-12f)/(track-thumb)).coerceIn(0f,1f)
                val offset=(fraction*(range-extent)).toInt()
                when(content) {
                    is ScrollView -> content.scrollTo(0,offset)
                    is HorizontalScrollView -> content.scrollTo(offset,0)
                    is ListView -> { val step=stride(content);content.setSelectionFromTop(offset/step,content.paddingTop-offset%step) }
                }
                invalidate()
            }
        }
        if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL) {
            dragging=false;parent?.requestDisallowInterceptTouchEvent(false)
            if(e.actionMasked==MotionEvent.ACTION_UP) performClick()
        }
        return true
    }
    override fun performClick():Boolean { super.performClick();return true }
}
