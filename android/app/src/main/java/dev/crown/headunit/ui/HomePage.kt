package dev.crown.headunit.ui

import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextClock
import dev.crown.headunit.media.AudioSource
import dev.crown.headunit.media.MediaRepository
import dev.crown.headunit.media.PhoneMode
import dev.crown.headunit.navigation.Page

/** Clock, outside temperature and the six launcher tiles; phone tiles follow the connection once a second. */
class HomePage(host:PageHost):CrownPage(host,Page.HOME) {
    private val main=Handler(Looper.getMainLooper())
    private val tick=object:Runnable {
        override fun run() { refresh(); main.postDelayed(this,1000) }
    }
    override fun build() {
        val outside=AmbientReadout(activity,fonts,420,52,40f).apply { dropShadow=true }
        surface.place(outside,430,46,420,52)
        renderers.add { outside.celsius=it.outsideCelsius }
        val clock=TextClock(activity).apply {
            format12Hour="h:mm"; format24Hour="HH:mm"; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,83.2f); typeface=fonts.tabular
            setShadowLayer(.01f,4f,4f,CrownPalette.shadow)
            setTextColor(CrownPalette.cream); gravity=android.view.Gravity.CENTER; includeFontPadding=false
        }
        surface.place(clock,430,86,420,136)
        val dateFormat=java.text.SimpleDateFormat("EEE d MMM yy",java.util.Locale.ENGLISH)
        fun today():String { dateFormat.timeZone=java.util.TimeZone.getDefault(); return dateFormat.format(java.util.Date()).uppercase(java.util.Locale.ROOT) }
        val date=label(today(),430,210,420,44,28.8f,align=Paint.Align.CENTER).apply { dropShadow=true }
        fun tile(name:String,column:Int,row:Int,click:()->Unit)=button(name,164+331*column,297+204*row,281,154,click=click)
        val noPhone=button("Link Phone",164,297,612,154) { host.navigate(Page.PHONE_LINK) }
        val linkedPhone=tile("BT AUDIO",0,0) {
            val media=MediaRepository.get(activity)
            when {
                media.projectionConnected->host.navigate(Page.NOW_PLAYING)
                media.bluetooth.phone.active->host.navigate(Page.BT_PHONE)
                media.choosePhone(PhoneMode.BLUETOOTH)->host.navigate(Page.BT_MUSIC)
            }
        }
        val linkPhone=tile("Link Phone",1,0) { host.navigate(Page.PHONE_LINK) }
        tile("Climate",2,0) { host.navigate(Page.CLIMATE) }
        tile("Apps",0,1) { host.navigate(Page.APPS) }
        tile("Radio",1,1) {
            if(MediaRepository.get(activity).select(AudioSource.RADIO)) host.navigate(Page.RADIO) else toast("Finish the call before changing audio source")
        }
        tile("Settings",2,1) { host.navigate(Page.SETTINGS) }
        updates.add {
            val day=today(); if(date.value!=day) date.value=day
            val media=MediaRepository.get(activity)
            val connected=media.projectionConnected || media.bluetooth.linked || media.bluetooth.musicConnected
            noPhone.visibility=if(connected)View.GONE else View.VISIBLE
            linkedPhone.visibility=if(connected)View.VISIBLE else View.GONE
            linkPhone.visibility=if(connected)View.VISIBLE else View.GONE
            linkedPhone.displayLabel=if(media.projectionConnected)media.phoneLabel() else "BT AUDIO"
            linkedPhone.contentDescription=if(media.projectionConnected) "Open ${media.phoneLabel()} Now Playing" else "Open Bluetooth audio"
        }
        refresh()
    }
    override fun attach() { main.removeCallbacks(tick); main.post(tick) }
    override fun close() { main.removeCallbacks(tick) }
}
