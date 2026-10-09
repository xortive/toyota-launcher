package dev.crown.headunit.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import dev.crown.headunit.headunit.HeadunitRepository

/** Everyday settings; hardware values come from FYT feedback, never guessed defaults. */
class HeadunitPages(private val activity:Activity,private val surface:CrownSurface,private val fonts:CrownFonts,
    private val page:String,private val navigate:(String)->Unit,private val blank:()->Unit,private val openAction:(ActionScreen)->Unit) {
    private val hardware=HeadunitRepository.get(activity)
    private val updates=mutableListOf<()->Unit>()
    private val observer:()->Unit={ updates.toList().forEach { it() } }
    private var attached=false
    fun attach() { if(!attached) { attached=true; hardware.observe(observer) } }
    fun close() { attached=false; hardware.unobserve(observer) }
    private fun rows():LinearLayout {
        val rows=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL }
        val scroll=ScrollView(activity).apply { clipChildren=true; clipToPadding=true; addView(rows); CrownControlStyle.scroll(this) }
        val clip=CrownScrollViewport(activity,scroll)
        surface.place(clip,66,if(page=="SUBWOOFER") 184 else 116,1148,if(page=="SUBWOOFER") 500 else 568); return rows
    }
    private fun row(rows:LinearLayout,name:String,detail:String,action:(()->Unit)?=null):SettingsRow =
        SettingsRow(activity,fonts,name,detail,boxed=action!=null).also { r ->
            rows.addView(r); action?.let { r.navigation(it) }
        }
    private fun adjustment(rows:LinearLayout,name:String,detail:String,minimum:Int,maximum:Int,value:()->Int?,label:(Int)->String={it.toString()},step:Int=1,save:(Int)->Unit) {
        val r=SettingsRow(activity,fonts,name,detail)
        val minus=CrownButton(activity,fonts,76,64,"−",description="Decrease $name").apply { textSizeOverride=37.8f }
        val bar=SettingsLevelBar(activity,fonts,minimum,maximum,label)
        val plus=CrownButton(activity,fonts,76,64,"+",description="Increase $name").apply { textSizeOverride=37.8f }
        r.addView(minus,LinearLayout.LayoutParams(84,72)); r.addView(bar,LinearLayout.LayoutParams(300,72).apply { leftMargin=16; rightMargin=16 }); r.addView(plus,LinearLayout.LayoutParams(84,72))
        rows.addView(r)
        minus.setOnClickListener { value()?.takeIf { it>minimum }?.let { save((it-step).coerceAtLeast(minimum)) } }
        plus.setOnClickListener { value()?.takeIf { it<maximum }?.let { save((it+step).coerceAtMost(maximum)) } }
        updates.add {
            val current=value()?.takeIf { it in minimum..maximum }
            r.showAction(current!=null); bar.value=current
            minus.actionAvailable=current!=null && current>minimum; plus.actionAvailable=current!=null && current<maximum
        }
    }
    private fun buttonToggle(rows:LinearLayout,name:String,detail:String,value:()->Int?,save:(Int)->Unit) {
        val r=SettingsRow(activity,fonts,name,detail); rows.addView(r)
        val button=r.toggle(fonts) { value()?.let { save(if(it==0)1 else 0) } }
        updates.add { val n=value(); r.showAction(n!=null); button.selectedState=n!=null && n!=0 }
    }
    fun build() {
        if(page=="EQUALIZER" || page=="SOUND_FIELD") { soundSettings(); return }
        val rows=rows()
        when(page) {
            "SOURCE_LEVELS" -> {
                row(rows,"Match source volume","Changes are saved immediately for each source.")
                listOf(Triple(0,"Radio","Headunit radio"),Triple(2,"Bluetooth calls","Headunit Bluetooth call channel"),
                    Triple(3,"Bluetooth audio","Headunit Bluetooth music"),Triple(6,"Media / phone projection","Android media apps and phone projection"),
                    Triple(7,"Native navigation","Navigation apps on this headunit, such as Maps and Waze")).forEach { (index,name,scope) ->
                    adjustment(rows,name,scope,0,20,{hardware.sound.sources[index]}) { hardware.audio(6,index,it) }
                }
                buttonToggle(rows,"Navigation mixing","Play native navigation prompts over music",{hardware.sound.values[14]}) { hardware.audio(9,it) }
                adjustment(rows,"Music under prompts","Music level during native navigation prompts",0,20,{hardware.sound.values[15]}) { hardware.audio(10,it) }
            }
            "SUBWOOFER" -> {
                adjustment(rows,"Subwoofer level","Headunit DSP output",0,10,{hardware.sound.values[26]}) { hardware.audio(23,it) }
                adjustment(rows,"Low-pass filter","Headunit subwoofer cutoff",0,250,{if(hardware.sound.values[1]==11)hardware.sound.subLowPass else null},{if(it==0)"Full" else "$it Hz"},step=10) { hardware.audio(25,0,it) }
                buttonToggle(rows,"Subwoofer","Enable headunit subwoofer output",{hardware.sound.values[38]}) { hardware.audio(36,it) }
            }
            "DISPLAY_SETTINGS" -> {
                val status=row(rows,"Display mode","")
                updates.add { status.subtitle.text=when(hardware.display[4]) {0->"Day — follows vehicle illumination";1->"Night — follows vehicle illumination";else->"Follows vehicle illumination"} }
                adjustment(rows,"Current brightness","Adjust the active display level",1,100,{hardware.display[31]},{"$it%"}) { hardware.brightness(10,it) }
                adjustment(rows,"Day brightness","Used with vehicle lights off",1,100,{hardware.display[32]},{"$it%"}) { hardware.brightness(11,it) }
                adjustment(rows,"Night brightness","Used with vehicle lights on",1,100,{hardware.display[33]},{"$it%"}) { hardware.brightness(12,it) }
                row(rows,"Screen off","Audio keeps playing. Tap the screen to return.",blank)
            }
            "CONNECTIVITY" -> connectivity(rows)
        }
        if(page in listOf("SOUND_FIELD","SOURCE_LEVELS","SUBWOOFER")) {
            val unavailable=row(rows,"Audio settings unavailable","")
            updates.add { unavailable.visibility=if(rows.childrenAvailableExcept(unavailable)) View.GONE else View.VISIBLE }
        }
    }
    private fun soundSettings() {
        val eq=page=="EQUALIZER"
        val sound=SoundSettingsLayout(activity,surface,fonts,{
            val s=hardware.sound
            if(eq) s.bands.filter { s.eq[it]!=null }.forEach { hardware.audio(1,it,s.eqMaximum/2) }
            else if(s.balance!=null && s.fade!=null) hardware.audio(3,8,8)
        },{ id,value -> hardware.audio(1,id,value) },{ x,y -> hardware.audio(3,x,y) },showTones=eq,showField=!eq)
        val unavailable=CrownLabel(activity,fonts,1148,64,if(eq) "Waiting for DSP bands" else "Sound field unavailable",28f,align=android.graphics.Paint.Align.CENTER)
        surface.place(unavailable,66,if(eq) 365 else 181,1148,64)
        val names=arrayOf("Custom","Standard","Rock","Soft","Classical","Pop","Hall","Jazz","Cinema")
        fun button(label:String,x:Int,w:Int,click:()->Unit):CrownButton {
            val b=CrownButton(activity,fonts,w,72,label).apply { textSizeOverride=37.8f }
            surface.place(b,x,599,w+8,80); b.setOnClickListener { click() }; return b
        }
        val preset=if(eq) button("Preset",66,266) {
            openAction(ActionScreen("sound-preset","Sound preset",options=names.toList(),selected=hardware.sound.values[10] ?: -1))
        } else null
        fun footerToggle(name:String,x:Int,callback:Int,command:Int):CrownButton {
            val b=CrownButton(activity,fonts,266,72,name,indicator=true,description=name).apply { textSizeOverride=37.8f }
            surface.place(b,x,599,274,80)
            b.setOnClickListener { hardware.sound.values[callback]?.let { hardware.audio(command,if(it==0)1 else 0) } }
            return b
        }
        val loud=if(eq) footerToggle("Loudness",360,11,5) else null
        val beep=if(eq) footerToggle("Button tone",654,4,8) else null
        button("Source level",948,266) { navigate("SOURCE_LEVELS") }
        updates.add {
            val s=hardware.sound
            sound.update(if(eq) s.bands.map { index ->
                val hz=s.frequencies.getValue(index)
                SoundTone(index,if(hz>=1000) "${hz/1000.0}k" else hz.toString(),0,s.eqMaximum,s.eqMaximum/2,s.eq[index])
            } else emptyList(),s.connected,if(eq) null else s.balance,if(eq) null else s.fade,16)
            unavailable.visibility=if(if(eq) s.bands.isEmpty() else s.balance==null || s.fade==null) View.VISIBLE else View.GONE
            preset?.actionAvailable=s.connected && s.values[10]!=null
            preset?.displayLabel=names.getOrNull(s.values[10] ?: -1) ?: "Preset"
            loud?.actionAvailable=s.connected && s.values[11]!=null; loud?.selectedState=s.values[11]==1
            beep?.actionAvailable=s.connected && s.values[4]!=null; beep?.selectedState=s.values[4]==1
        }
    }
    private fun open(intent:Intent,fallback:String?=null) {
        runCatching { activity.startActivity(intent) }.onFailure {
            if(fallback!=null)runCatching { activity.startActivity(Intent(fallback)) }.onFailure { toast("Android settings unavailable") }
            else toast("Android settings unavailable")
        }
    }
    private fun toast(message:String)=Toast.makeText(activity,message,Toast.LENGTH_LONG).show()
    private fun connectivity(rows:LinearLayout) {
        val manager=activity.getSystemService(ConnectivityManager::class.java)
        val wifi=activity.applicationContext.getSystemService(WifiManager::class.java)
        val network=row(rows,"Network","")
        updates.add {
            val capability=manager.getNetworkCapabilities(manager.activeNetwork)
            val transport=when { capability?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true->"Wi-Fi";capability?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)==true->"Mobile data";capability?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)==true->"Ethernet";else->"Disconnected" }
            val internet=if(capability?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true) "Internet available" else "No verified internet connection"
            network.subtitle.text="$transport · $internet"
        }
        row(rows,"Wi-Fi",if(wifi.isWifiEnabled) "Wi-Fi on · choose a network or switch off" else "Wi-Fi off · enable and choose a network") {
            open(Intent(if(Build.VERSION.SDK_INT>=29)Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS),Settings.ACTION_WIFI_SETTINGS)
        }
        row(rows,"Hotspot","Configure sharing in Android settings") {
            open(Intent().setComponent(android.content.ComponentName("com.android.settings","com.android.settings.TetherSettings")),Settings.ACTION_WIRELESS_SETTINGS)
        }
        row(rows,"Select phone","Pair phones and select Bluetooth audio") { navigate("BT_DEVICES") }
        row(rows,"Phone connection","Choose Bluetooth audio or phone projection") { navigate("PHONE_LINK") }
    }
}
