package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint

class SettingsLevelBar(context:Context,private val fonts:CrownFonts,private val minimum:Int,private var maximum:Int,private val label:(Int)->String):DesignView(context,300f,72f) {
    fun upperBound(value:Int) { require(value>minimum);maximum=value;invalidate() }
    var value:Int?=null
        set(v) { field=v; contentDescription=v?.let(label) ?: "Unavailable"; invalidate() }
    override fun onDraw(canvas:Canvas) {
        start(canvas)
        value?.let { text(canvas,label(it),150f,17f,28f,fonts.tabular,CrownPalette.cream) }
        paint.shader=null; paint.style=Paint.Style.FILL
        val filled=value?.let { ((it-minimum).toFloat()/(maximum-minimum)*20).toInt() } ?: 0
        repeat(20) { i -> paint.color=if(i<filled) CrownPalette.yellow else CrownPalette.shadow; val x=10f+i*14f; canvas.drawRect(x,43f,x+10f,65f,paint) }
        canvas.restore()
    }
}
