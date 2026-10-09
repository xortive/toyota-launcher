package dev.crown.headunit.ui

import android.content.Context

object AudioTabs {
    fun place(context:Context,surface:CrownSurface,fonts:CrownFonts,page:String,navigate:(String)->Unit) {
        listOf("Headunit EQ" to "EQUALIZER","Headunit Fader" to "SOUND_FIELD","Vehicle amp" to "VEHICLE_SETTINGS","Subwoofer" to "SUBWOOFER").forEachIndexed { index,(name,target) ->
            val button=CrownButton(context,fonts,266,58,name).apply { textSizeOverride=32f; selectedState=page==target }
            surface.place(button,66+index*294,104,274,66)
            button.setOnClickListener { if(page!=target) navigate(target) }
        }
    }
}
