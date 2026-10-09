package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.crown.headunit.media.BluetoothState

/** Phone-reported HFP levels, not the headunit's own battery or network. */
class PhoneStatusView(context:Context):DesignView(context,166f,72f) {
    private var signal:Int?=null
    private var battery:Int?=null
    fun update(state:BluetoothState) {
        visibility=if(state.linked || state.musicConnected) VISIBLE else GONE
        signal=state.signalLevel; battery=state.batteryLevel
        contentDescription="Phone cellular signal ${signal?.let { "$it of 5" } ?: "unavailable"}; phone battery ${battery?.let { "$it of 5" } ?: "unavailable"}"
        invalidate()
    }
    override fun onDraw(canvas:Canvas) {
        start(canvas);paint.shader=null;paint.style=Paint.Style.FILL
        repeat(5) { i ->
            paint.color=if(signal!=null && i<signal!!) CrownPalette.cream else Color.rgb(67,92,94)
            val x=8f+i*13f
            canvas.drawRect(x,52f-(i+1)*7f,x+9f,52f,paint)
        }
        paint.color=CrownPalette.cream;paint.style=Paint.Style.STROKE;paint.strokeWidth=3f
        canvas.drawRect(98f,21f,152f,51f,paint)
        paint.style=Paint.Style.FILL;canvas.drawRect(153f,29f,158f,43f,paint)
        repeat(5) { i ->
            paint.color=if(battery!=null && i<battery!!) CrownPalette.cream else Color.rgb(67,92,94)
            val x=103f+i*9f
            canvas.drawRect(x,26f,x+6f,46f,paint)
        }
        canvas.restore()
    }
}
