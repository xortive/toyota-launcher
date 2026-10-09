package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.view.MotionEvent
import dev.crown.headunit.media.MediaRepository

/** Interactive projection stand-in; no receiver or phone protocol is simulated. */
class ProjectionPreviewView(context:Context,private val home:()->Unit):DesignView(context,1280f,632f) {
    private val fonts=CrownFonts(context)
    private val media=MediaRepository.get(context)
    private val carPlayReference=if(dev.crown.headunit.EmulatorPreview.enabled) runCatching {
        context.assets.open("carplay-reference.jpg").use { BitmapFactory.decodeStream(it) }
    }.getOrNull() else null
    private var screen="Dashboard"
    private var playing=true
    init { isClickable=true; contentDescription="Phone projection preview" }
    override fun onDraw(canvas:Canvas) {
        start(canvas)
        if(media.phoneLabel()=="CarPlay" && carPlayReference!=null) {
            paint.shader=null;paint.color=Color.BLACK;canvas.drawRect(0f,0f,1280f,632f,paint)
            val scale=maxOf(1280f/carPlayReference.width,632f/carPlayReference.height)
            val w=carPlayReference.width*scale;val h=carPlayReference.height*scale
            canvas.clipRect(0f,0f,1280f,632f)
            paint.isFilterBitmap=true
            canvas.drawBitmap(carPlayReference,null,RectF((1280f-w)/2,(632f-h)/2,(1280f+w)/2,(632f+h)/2),paint)
            canvas.restore();return
        }
        paint.shader=null; paint.color=Color.rgb(12,18,28); canvas.drawRect(0f,0f,1280f,632f,paint)
        paint.color=Color.rgb(25,35,49); canvas.drawRect(0f,0f,118f,632f,paint)
        text(canvas,"‹",59f,55f,64f,fonts.light,Color.WHITE)
        text(canvas,"11:03",59f,130f,24f,fonts.light,Color.WHITE)
        listOf("⌂","MAP","♫","TEL").forEachIndexed { i,name->text(canvas,name,59f,240f+i*96f,if(i==0)48f else 26f,fonts.light,Color.WHITE) }
        text(canvas,"${media.phoneLabel()} preview",155f,46f,26f,fonts.light,Color.LTGRAY,Paint.Align.LEFT)
        when(screen) {
            "Music"->{
                text(canvas,media.bluetooth.title,700f,220f,64f,fonts.light,Color.WHITE)
                text(canvas,"${media.bluetooth.artist} · ${media.bluetooth.album}",700f,300f,32f,fonts.light,Color.LTGRAY)
                text(canvas,"‹       ${if(playing) "Ⅱ" else "▶"}       ›",700f,440f,64f,fonts.light,Color.WHITE)
            }
            "Phone"->{
                text(canvas,"Phone",700f,170f,56f,fonts.light,Color.WHITE)
                media.bluetooth.contacts.take(4).forEachIndexed { i,c->text(canvas,c.name,700f,260f+i*74f,36f,fonts.light,Color.WHITE) }
            }
            else->{
                paint.color=Color.rgb(48,75,79); canvas.drawRoundRect(155f,95f,805f,586f,22f,22f,paint)
                paint.color=Color.rgb(116,134,116); paint.strokeWidth=28f
                canvas.drawLine(180f,490f,735f,185f,paint); canvas.drawLine(170f,240f,775f,405f,paint)
                paint.color=Color.rgb(66,155,231); paint.strokeWidth=14f; canvas.drawLine(450f,560f,450f,330f,paint); canvas.drawLine(450f,330f,680f,210f,paint)
                text(canvas,"↑",450f,410f,64f,fonts.light,Color.WHITE)
                paint.color=Color.rgb(28,43,57); canvas.drawRoundRect(832f,95f,1240f,330f,22f,22f,paint); canvas.drawRoundRect(832f,354f,1240f,586f,22f,22f,paint)
                text(canvas,"Navigation",1036f,145f,34f,fonts.light,Color.WHITE)
                text(canvas,"Turn right",1036f,230f,32f,fonts.light,Color.WHITE)
                text(canvas,"Music",1036f,406f,34f,fonts.light,Color.WHITE)
                text(canvas,media.bluetooth.title,1036f,475f,30f,fonts.light,Color.WHITE)
                text(canvas,if(playing)"Ⅱ" else "▶",1036f,550f,42f,fonts.light,Color.WHITE)
            }
        }
        canvas.restore()
    }
    override fun onTouchEvent(event:MotionEvent):Boolean {
        if(media.phoneLabel()=="CarPlay" && carPlayReference!=null) {
            if(event.action==MotionEvent.ACTION_UP) performClick()
            return true
        }
        if(event.action==MotionEvent.ACTION_UP) {
            val x=event.x*1280/width; val y=event.y*632/height
            if(x<118 && y<100) home()
            else if(x<118) screen=when { y<288->"Dashboard"; y<384->"Map"; y<480->"Music"; else->"Phone" }
            else if(screen=="Music" && y>380) {
                if(x<570)media.btCommand(0) else if(x>830)media.btCommand(1) else playing=!playing
            } else if(x>830 && y>350) { screen="Music"; playing=!playing }
            performClick(); invalidate()
        }
        return true
    }
    override fun performClick():Boolean { super.performClick(); return true }
}
