package dev.crown.headunit.ui

import android.content.Context
import dev.crown.headunit.navigation.Page

object AudioTabs {
    fun place(context:Context,surface:CrownSurface,fonts:CrownFonts,page:Page,navigate:(Page)->Unit) {
        listOf("Headunit EQ" to Page.EQUALIZER,"Headunit Fader" to Page.SOUND_FIELD,"Vehicle amp" to Page.VEHICLE_SETTINGS,"Subwoofer" to Page.SUBWOOFER).forEachIndexed { index,(name,target) ->
            val button=CrownButton(context,fonts,266,58,name).apply { textSizeOverride=32f; selectedState=page==target }
            surface.place(button,66+index*294,104,274,66)
            button.setOnClickListener { if(page!=target) navigate(target) }
        }
    }
}
