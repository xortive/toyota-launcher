package dev.crown.headunit.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View

/** Shared climate-button faces, borders and hard shadows for native menu controls. */
object CrownControlStyle {
    fun field()=GradientDrawable().apply {
        setColor(Color.rgb(25,45,48)); cornerRadius=2f
        setStroke(2,CrownPalette.shadow)
    }
    fun row()=LayerDrawable(arrayOf(
        GradientDrawable().apply { setColor(CrownPalette.shadow); cornerRadius=5f },
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(Color.rgb(62,88,91),Color.rgb(10,24,28))).apply {
            cornerRadius=5f; setStroke(2,Color.rgb(221,223,189))
        }
    )).apply { setLayerInset(0,8,8,0,0); setLayerInset(1,0,0,8,8) }
    /** Scrolling stays native; CrownScrollViewport draws the rail outside the content. */
    fun scroll(view:View) {
        view.isVerticalScrollBarEnabled=false
        view.isHorizontalScrollBarEnabled=false
        view.overScrollMode=View.OVER_SCROLL_NEVER
    }
}
