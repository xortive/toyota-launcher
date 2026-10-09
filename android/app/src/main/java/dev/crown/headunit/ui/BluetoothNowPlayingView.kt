package dev.crown.headunit.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import dev.crown.headunit.R

/** Toyota-style cover space and icon-led metadata; no invented artwork or playback timing. */
class BluetoothCoverView(context:Context):DesignView(context,320f,320f) {
    override fun onDraw(canvas:Canvas) {
        start(canvas)
        paint.shader=null; paint.style=Paint.Style.FILL; paint.color=CrownPalette.shadow
        canvas.drawRect(0f,0f,320f,320f,paint)
        paint.color=CrownPalette.background; canvas.drawRect(2f,2f,318f,318f,paint)
        icon(canvas,R.drawable.media_album,102f,102f,116,CrownPalette.cream)
        canvas.restore()
    }
}
class BluetoothMetadataPanel(context:Context):DesignView(context,788f,340f) {
    override fun onDraw(canvas:Canvas) {
        start(canvas)
        paint.shader=null; paint.style=Paint.Style.FILL; paint.color=CrownPalette.shadow
        canvas.drawRect(0f,0f,788f,340f,paint)
        paint.color=CrownPalette.background; canvas.drawRect(2f,2f,786f,338f,paint)
        paint.color=CrownPalette.shadow
        canvas.drawRect(22f,109f,766f,111f,paint)
        canvas.drawRect(22f,219f,766f,221f,paint)
        listOf(R.drawable.media_artist,R.drawable.media_track,R.drawable.media_album).forEachIndexed { i,id ->
            icon(canvas,id,24f,34f+i*110,42,CrownPalette.cream)
        }
        canvas.restore()
    }
}
