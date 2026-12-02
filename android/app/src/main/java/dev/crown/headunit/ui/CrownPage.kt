package dev.crown.headunit.ui

import android.app.Activity
import android.content.Context
import android.graphics.Paint
import android.widget.Toast
import dev.crown.headunit.data.VehicleSource
import dev.crown.headunit.model.VehicleState
import dev.crown.headunit.navigation.Page
import dev.crown.headunit.navigation.spec

/** Shows [message] as a long toast; every launcher page reports short results this way. */
fun Context.toast(message:String) { Toast.makeText(this,message,Toast.LENGTH_LONG).show() }

/** The heading language chosen in Launcher settings; Japanese is the default. */
object TitleLanguage {
    private fun prefs(context:Context)=context.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    fun japanese(context:Context)=prefs(context).getBoolean("japanese-titles",true)
    fun setJapanese(context:Context,japanese:Boolean) { prefs(context).edit().putBoolean("japanese-titles",japanese).apply() }
}

/** Places a [CrownButton] whose face is w × h at x, y; the extra 8 px hold its hard shadow. */
fun CrownSurface.button(fonts:CrownFonts,text:String,x:Int,y:Int,w:Int,h:Int,icon:Int?=null,indicator:Boolean=false,flat:Boolean=false,
    description:String=text,textSize:Float?=37.8f,click:()->Unit):CrownButton {
    val view=CrownButton(context,fonts,w,h,text,icon,indicator,flat,description).apply { textSizeOverride=textSize }
    view.setOnClickListener { click() }
    place(view,x,y,w+8,h+8)
    return view
}

fun CrownSurface.label(fonts:CrownFonts,text:String,x:Int,y:Int,w:Int,h:Int,size:Float=26f,numeric:Boolean=false,gradient:Boolean=false,align:Paint.Align=Paint.Align.LEFT):CrownLabel {
    val view=CrownLabel(context,fonts,w,h,text,size,numeric,gradient,align)
    place(view,x,y,w,h)
    return view
}

/** What a page may ask of the activity that shows it. */
interface PageHost {
    val activity:Activity
    val surface:CrownSurface
    val fonts:CrownFonts
    /** The vehicle connection behind the climate controls; the emulator can switch it to a demo vehicle. */
    val vehicle:VehicleSource
    val vehicleState:VehicleState
    val liveVehicle:Boolean
    fun useLiveVehicle(enabled:Boolean)
    /** Shows [page]; [tab] replaces the current page in the path when switching between tabs. */
    fun navigate(page:Page,tab:Boolean=false)
    fun back()
    /** Opens a full-page action screen on top of this page. */
    fun open(screen:ActionScreen)
    /** Rewrites the header title from the page's [CrownPage.title] or its PageSpec title. */
    fun updateTitle()
    /** Whether [page] is still the page on screen; background work checks this before touching views. */
    fun showing(page:CrownPage):Boolean
}

/**
 * One launcher page drawn on the host's surface. The router calls [build] once, [attach] when the page
 * becomes visible or the activity resumes, and [close] when it pauses or the page is replaced.
 */
abstract class CrownPage(protected val host:PageHost,val page:Page) {
    protected val activity get()=host.activity
    protected val surface get()=host.surface
    protected val fonts get()=host.fonts
    /** Refresh functions for the page's own data; [refresh] runs them all. */
    protected val updates=mutableListOf<()->Unit>()
    /** Functions that redraw vehicle values; the router runs them on every vehicle update. */
    val renderers=mutableListOf<(VehicleState)->Unit>()
    /** The header title when it depends on live state; null uses the PageSpec title. */
    open val title:String? get()=null
    protected val japaneseTitles get()=TitleLanguage.japanese(activity)
    abstract fun build()
    /** Adds page-specific controls to the header, between the title and the phone button. */
    open fun header() {}
    open fun attach() {}
    open fun close() {}
    /** The vehicle connection status or raw callback log changed. */
    open fun diagnosticsChanged() {}
    open fun permissionResult(requestCode:Int,granted:Boolean) {}
    fun render(state:VehicleState) { renderers.forEach { it(state) } }
    protected fun refresh() { updates.toList().forEach { it() } }
    protected fun toast(message:String)=activity.toast(message)
    protected fun button(text:String,x:Int,y:Int,w:Int,h:Int,icon:Int?=null,indicator:Boolean=false,flat:Boolean=false,description:String=text,
        textSize:Float?=37.8f,click:()->Unit)=surface.button(fonts,text,x,y,w,h,icon,indicator,flat,description,textSize,click)
    protected fun label(text:String,x:Int,y:Int,w:Int,h:Int,size:Float=26f,numeric:Boolean=false,gradient:Boolean=false,align:Paint.Align=Paint.Align.LEFT)=
        surface.label(fonts,text,x,y,w,h,size,numeric,gradient,align)
    protected fun settingsList(x:Int,y:Int,w:Int,h:Int)=SettingsList(activity,fonts,surface,x,y,w,h,updates)
    protected val spec get()=page.spec
}
