package dev.crown.headunit.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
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
    private val main=Handler(Looper.getMainLooper())
    private var refreshNetwork:(()->Unit)?=null
    private var networkCallback:ConnectivityManager.NetworkCallback?=null
    fun attach() {
        if(attached) return
        attached=true; hardware.observe(observer)
        refreshNetwork?.let { refresh ->
            refresh()
            networkCallback=object:ConnectivityManager.NetworkCallback() {
                private fun changed() { main.post { if(attached) refresh() } }
                override fun onAvailable(network:Network) { changed() }
                override fun onCapabilitiesChanged(network:Network,capabilities:NetworkCapabilities) { changed() }
                override fun onLost(network:Network) { changed() }
            }.also { activity.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(it) }
        }
    }
    fun close() {
        attached=false; hardware.unobserve(observer)
        networkCallback?.let { runCatching { activity.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        networkCallback=null
    }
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
    private fun adjustment(rows:LinearLayout,name:String,detail:String,minimum:Int,maximum:Int,value:()->Int?,label:(Int)->String={it.toString()},step:Int=1,writable:()->Boolean={true},upperBound:()->Int={maximum},save:(Int)->Unit):SettingsRow {
        val r=SettingsRow(activity,fonts,name,detail)
        val minus=CrownButton(activity,fonts,76,64,"−",description="Decrease $name").apply { textSizeOverride=37.8f }
        val bar=SettingsLevelBar(activity,fonts,minimum,maximum,label)
        val plus=CrownButton(activity,fonts,76,64,"+",description="Increase $name").apply { textSizeOverride=37.8f }
        r.addView(minus,LinearLayout.LayoutParams(84,72)); r.addView(bar,LinearLayout.LayoutParams(300,72).apply { leftMargin=16; rightMargin=16 }); r.addView(plus,LinearLayout.LayoutParams(84,72))
        rows.addView(r)
        minus.setOnClickListener { if(writable())value()?.takeIf { it>minimum }?.let { save((it-step).coerceAtLeast(minimum)) } }
        plus.setOnClickListener { if(writable())value()?.takeIf { it<upperBound() }?.let { save((it+step).coerceAtMost(upperBound())) } }
        updates.add {
            val limit=upperBound();bar.upperBound(limit)
            val current=value()?.takeIf { it in minimum..limit }
            r.showAction(current!=null); bar.value=current
            minus.actionAvailable=writable() && current!=null && current>minimum; plus.actionAvailable=writable() && current!=null && current<limit
        }
        return r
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
                    val r=adjustment(rows,name,scope,0,20,{hardware.sound.sourceValue(index)},upperBound={hardware.sound.sourceWriteMaximum}) { hardware.audio(6,index,it) }
                    updates.add {
                        val s=hardware.sound;val raw=s.sources[index]
                        r.subtitle.text=if(s.knownSourceMaximum!=null) {
                            if(raw!=null && raw>s.sourceWriteMaximum)"Reported $raw · limit ${s.sourceWriteMaximum} FYT steps" else "0–${s.sourceWriteMaximum} FYT steps"
                        } else "FYT steps · hardware may clamp"
                    }
                }
                buttonToggle(rows,"Navigation mixing","Play native navigation prompts over music",{hardware.sound.values[14]}) { hardware.audio(9,it) }
                adjustment(rows,"Music under prompts","Music level during native navigation prompts",0,20,{hardware.sound.values[15]}) { hardware.audio(10,it) }
            }
            "SUBWOOFER" -> {
                adjustment(rows,"Subwoofer level","Headunit DSP output",0,10,{hardware.sound.values[26]}) { hardware.audio(23,it) }
                val sub=dev.crown.headunit.headunit.DspSubwoofer
                for((chip,face,name) in listOf(Triple(11,0,"Low-pass filter"),Triple(12,0,"Subwoofer cutoff"),Triple(13,0,"Subwoofer high-pass"),Triple(13,256,"Subwoofer low-pass"))) {
                    val range=sub.range(chip,face)!!
                    adjustment(rows,name,"Headunit subwoofer cutoff",range.first,range.last,{sub.value(hardware.sound,chip,face)},
                        {if(chip==11 && it==0)"Full" else "$it Hz"},step=10,
                        writable={hardware.sound.values[1]==chip && sub.valid(hardware.sound,intArrayOf(face,sub.value(hardware.sound,chip,face) ?: -1))}) {hardware.audio(25,face,it)}
                }
                buttonToggle(rows,"Amplifier output","Headunit amplifier control",{sub.amplifier(hardware.sound)}) { hardware.audio(7,it) }
                row(rows,"DSP controls","Filters, bass enhancement and channel timing") { navigate("DSP_SETTINGS") }
            }
            "DSP_SETTINGS" -> dspSettings(rows)
            "DISPLAY_SETTINGS" -> {
                val status=row(rows,"Display mode","")
                updates.add { status.subtitle.text=when(hardware.display[4]) {0->"Day — follows vehicle illumination";1->"Night — follows vehicle illumination";else->"Follows vehicle illumination"} }
                adjustment(rows,"Current brightness","Adjust the active display level",1,100,{hardware.display[31]},{"$it%"}) { hardware.brightness(10,it) }
                adjustment(rows,"Day brightness","Used with vehicle lights off",1,100,{hardware.display[32]},{"$it%"}) { hardware.brightness(11,it) }
                adjustment(rows,"Night brightness","Used with vehicle lights on",1,100,{hardware.display[33]},{"$it%"}) { hardware.brightness(12,it) }
                row(rows,"Screen off","Audio keeps playing. Use a headunit key to wake the display.",blank)
            }
            "CONNECTIVITY" -> connectivity(rows)
        }
        if(page in listOf("SOUND_FIELD","SOURCE_LEVELS","SUBWOOFER")) {
            val unavailable=row(rows,"Audio settings unavailable","")
            updates.add { unavailable.visibility=if(rows.childrenAvailableExcept(unavailable)) View.GONE else View.VISIBLE }
        }
    }
    private fun dspSettings(rows:LinearLayout) {
        val fx=dev.crown.headunit.headunit.DspEffects
        val status=row(rows,"Advanced audio","")
        updates.add {
            val s=hardware.sound
            status.subtitle.text=if(!s.connected)"Audio settings unavailable" else if(!fx.supported(s))"DSP controls unavailable for this chip"
                else if(s.filters.isEmpty() && s.bassGain.isEmpty() && s.bassFrequency.isEmpty() && s.delays.isEmpty() && s.enhancement.isEmpty() && fx.enabled(s,64)==null && fx.enabled(s,32)==null)"Waiting for DSP feedback" else if(s.values[1]==11)"Filters, bass and timing" else "Filters"
        }
        val factory=activity.packageManager.getLaunchIntentForPackage("com.syu.eq")?.takeIf { it.resolveActivity(activity.packageManager)!=null }
        val factoryInstalled=runCatching { activity.packageManager.getApplicationInfo("com.syu.eq",android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS) }.isSuccess
        row(rows,"Factory audio",if(factory!=null)"Additional controls in the installed audio app" else if(factoryInstalled)"Unavailable" else "Not installed",
            if(factory==null)null else { { runCatching { activity.startActivity(factory) }.onFailure { toast("Factory audio app unavailable") };Unit } })
        fun reported(value:()->Int?)=if(fx.supported(hardware.sound) && hardware.sound.values[1]==11)value() else null
        fun reset(label:String,kind:Int,detail:String) {
            val r=row(rows,label,detail) {
                openAction(ActionScreen("dsp-reset",label,detail,options=listOf("Restore defaults"),confirm=true,args=listOf(hardware.dspRevision.toString(),kind.toString())))
            }
            updates.add { r.showAction(fx.valid(hardware.sound,24,intArrayOf(kind))) }
        }
        val filterHeading=row(rows,"Filters","Front and rear high-pass and low-pass filters")
        updates.add { filterHeading.visibility=if(fx.supported(hardware.sound) && hardware.sound.filters.isNotEmpty())View.VISIBLE else View.GONE }
        fx.filters.forEach { (face,name) ->
            val range=fx.filterRange(face)
            val r=adjustment(rows,name,"Full bypasses this filter",range.first,range.last,
                {hardware.sound.takeIf { fx.supported(it) && face in fx.filterFaces(it) }?.filters?.get(face)},
                {fx.filterLabel(face,it)},writable={fx.valid(hardware.sound,29,intArrayOf(face,hardware.sound.filters[face] ?: -1))}) { hardware.audio(29,face,it) }
            updates.add { r.visibility=if(face in fx.filterFaces(hardware.sound))View.VISIBLE else View.GONE }
        }
        fx.filterTypeFaces.forEach { (face,name) ->
            val r=row(rows,name,"") {
                openAction(ActionScreen("dsp-filter-type",name,"Applies to the supported filters. Cutoff frequencies are kept.",
                    options=fx.filterTypeNames.values.toList(),args=listOf(hardware.dspRevision.toString(),face.toString())))
            }
            updates.add {
                val s=hardware.sound;val type=fx.filterType(s,face)
                r.subtitle.text=fx.filterTypeNames[type] ?: "Waiting for filter type"
                r.showAction(type!=null && fx.valid(s,56,intArrayOf(face,type)))
            }
        }
        reset("Restore filters",5,"Restore the supported filters to Full? Filter types also return to their defaults.")
        val bassHeading=row(rows,"Bass enhancement","Front and rear bass boost; Off bypasses the boost")
        updates.add { bassHeading.visibility=if(fx.supported(hardware.sound) && (hardware.sound.bassGain.isNotEmpty() || hardware.sound.bassFrequency.isNotEmpty()))View.VISIBLE else View.GONE }
        buttonToggle(rows,"Bass boost","Enable bass enhancement",{fx.bassEnabled(hardware.sound)}) { hardware.audio(26,it) }
        fx.bassFaces.forEach { (face,name) ->
            for(directHz in listOf(false,true)) {
                val range=if(directHz)30..300 else fx.bassFrequencies.indices
                adjustment(rows,"$name bass frequency","Bass boost center",range.first,range.last,
                    {hardware.sound.takeIf {fx.supported(it) && face in fx.bassFaces(it) && (it.values[1]==12)==directHz}?.bassFrequency?.get(face)},
                    {if(directHz) { if(it==30)"Off" else "$it Hz" } else if(it==0)"Off" else "${fx.bassFrequencies[it]} Hz"},
                    writable={fx.valid(hardware.sound,28,intArrayOf(face,hardware.sound.bassFrequency[face] ?: -1))}) { hardware.audio(28,face,it) }
            }
            val level=adjustment(rows,"$name bass level","FYT steps",0,12,
                {hardware.sound.takeIf {fx.supported(it) && face in fx.bassFaces(it)}?.let { fx.bassLevel(it,face) }},
                writable={fx.valid(hardware.sound,27,intArrayOf(face,fx.bassLevel(hardware.sound,face) ?: -1))},
                upperBound={fx.bassMaximum(hardware.sound)}) { hardware.audio(27,face,it) }
            updates.add { val s=hardware.sound;val raw=s.bassGain[face];level.subtitle.text=if(raw!=null && raw>fx.bassMaximum(s))"Reported $raw · limit ${fx.bassMaximum(s)} FYT steps" else "FYT steps" }
        }
        val bassRestore=row(rows,"Restore bass","") {
            val detail=if(hardware.sound.values[1]==12)"Restore bass to Off and zero level? This also turns off stereo/spatial enhancement and restores subwoofer level and cutoff defaults." else "Restore front and rear bass boost to Off and zero level?"
            openAction(ActionScreen("dsp-reset","Restore bass",detail,options=listOf("Restore defaults"),confirm=true,args=listOf(hardware.dspRevision.toString(),"4")))
        }
        updates.add {
            bassRestore.subtitle.text=if(hardware.sound.values[1]==12)"Includes stereo/spatial and subwoofer defaults" else "Restore front and rear bass boost to Off and zero level?"
            bassRestore.showAction(fx.valid(hardware.sound,24,intArrayOf(4)))
        }
        buttonToggle(rows,"Stereo widening","Widen the stereo image",{fx.stereoWidening(hardware.sound)}) { hardware.audio(64,it) }
        adjustment(rows,"Spatial level","3D enhancement; zero turns it off",0,10,{fx.spatialLevel(hardware.sound)},{if(it==0)"Off" else it.toString()},
            writable={fx.valid(hardware.sound,65,intArrayOf(fx.spatialLevel(hardware.sound) ?: -1))}) { hardware.audio(65,it) }
        buttonToggle(rows,"Channel delay","Enable to adjust speaker timing",{fx.enabled(hardware.sound,64)}) { hardware.audio(64,it) }
        buttonToggle(rows,"Surround processing","Enable C7738 surround and timing",{if(hardware.sound.values[1]==13)fx.delayEnabled(hardware.sound) else null}) {hardware.audio(30,it)}
        (fx.channels+mapOf(65536 to "Front group",131072 to "Rear group")).forEach { (face,name) ->
            val r=adjustment(rows,"$name delay","0–8 ms",0,100,{fx.delayValue(hardware.sound,face)},{fx.delayLabel(it)},writable={fx.delayEnabled(hardware.sound)==1}) { hardware.audio(32,face,it) }
            updates.add { r.subtitle.text=when(fx.delayEnabled(hardware.sound)) { 1->"0–8 ms";0->"Enable timing processing to adjust";else->"Delay state unavailable" } }
        }
        val timingRestore=row(rows,"Restore timing","") {
            val detail=if(hardware.sound.values[1]==13)"Restore channel delays (2.00, 0.96, 0.96, 0.00 ms), group delays to zero, and sound-field defaults? Saved surround settings are cleared; the current on/off state is kept." else "Enable delay. Front: left 2.00, right 0.96 ms. Rear: left 0.96, right 0.00 ms?"
            openAction(ActionScreen("dsp-reset","Restore timing",detail,options=listOf("Restore defaults"),confirm=true,args=listOf(hardware.dspRevision.toString(),"3")))
        }
        updates.add {timingRestore.subtitle.text=if(hardware.sound.values[1]==13)"Includes sound-field and saved surround defaults" else "Enable delay and restore channel defaults";timingRestore.showAction(fx.valid(hardware.sound,24,intArrayOf(3)))}
        buttonToggle(rows,"Stereo enhancement","Enable to adjust its sound levels",{fx.enabled(hardware.sound,32)}) { hardware.audio(30,it) }
        fx.enhancements.forEachIndexed { index,name ->
            val r=adjustment(rows,name,if(index==4)"Enhancement crossover" else "FYT steps",0,20,{reported { hardware.sound.enhancement[index] }},{if(index==4)"${fx.crossoverFrequencies[it]} Hz" else it.toString()},writable={fx.enabled(hardware.sound,32)==1}) { hardware.audio(63,index,it) }
            updates.add { r.subtitle.text=when(fx.enabled(hardware.sound,32)) { 1->if(index==4)"Enhancement crossover" else "FYT steps";0->"Enable Stereo enhancement to adjust";else->"Enhancement state unavailable" } }
        }
        reset("Restore enhancement",6,"Turn stereo enhancement off and restore its factory parameter defaults?")
    }
    private fun soundSettings() {
        val eq=page=="EQUALIZER"
        val sound=SoundSettingsLayout(activity,surface,fonts,{
            val s=hardware.sound
            if(eq) s.bands.filter { s.eq[it]!=null }.forEach { hardware.audio(1,it,s.eqMaximum/2) }
            else if(s.balance!=null && s.fade!=null) hardware.audio(3,8,8)
        },{ id,value -> hardware.audio(1,id,value) },{ x,y -> hardware.audio(3,x,y) },showTones=eq,showField=!eq,
            resetLabel=if(eq)"Flatten" else "Center",resetDescription=if(eq)"Flatten EQ gains; keep frequency and Q" else "Center sound field")
        if(eq) {
            fun extra(label:String,x:Int,width:Int,action:()->Unit):CrownButton = CrownButton(activity,fonts,width,56,label).apply {
                textSizeOverride=28f;surface.place(this,x,184,width+8,64);setOnClickListener { action() }
            }
            val details=extra("Band details",300,266) {
                val s=hardware.sound;val bands=s.bands.filter { dev.crown.headunit.headunit.DspEq.editable(s,it) }
                openAction(ActionScreen("eq-band","EQ band",options=bands.map { "Band ${it+1} · ${s.frequencies[it]} Hz" },args=listOf(hardware.dspRevision.toString())+bands.map { it.toString() }))
            }
            val save=extra("Save EQ",588,266) {
                val slots=dev.crown.headunit.headunit.DspEq.saveSlots(hardware.sound)
                openAction(ActionScreen("eq-save-slot","Save EQ","Saves frequency, gain and Q, then selects the preset. Edits to a custom preset also save automatically.",options=slots.map { dev.crown.headunit.headunit.DspEq.slotName(it) },args=listOf(hardware.dspRevision.toString())+slots.map { it.toString() }))
            }
            val reset=extra("Reset EQ",876,338) {
                openAction(ActionScreen("eq-reset","Reset EQ","Restore EQ defaults and erase saved custom EQ presets? Other sound settings are kept.",options=listOf("Reset EQ"),confirm=true,args=listOf(hardware.dspRevision.toString())))
            }
            updates.add {
                val s=hardware.sound
                details.actionAvailable=s.bands.any { dev.crown.headunit.headunit.DspEq.editable(s,it) }
                save.actionAvailable=dev.crown.headunit.headunit.DspEq.saveSlots(s).isNotEmpty()
                reset.actionAvailable=dev.crown.headunit.headunit.DspEq.valid(s,24,intArrayOf(1))
            }
        }
        val unavailable=CrownLabel(activity,fonts,1148,64,if(eq) "Waiting for DSP bands" else "Sound field unavailable",28f,align=android.graphics.Paint.Align.CENTER)
        surface.place(unavailable,66,if(eq) 365 else 181,1148,64)
        val names=arrayOf("Custom","Standard","Rock","Soft","Classical","Pop","Hall","Jazz","Cinema")
        fun button(label:String,x:Int,w:Int,click:()->Unit):CrownButton {
            val b=CrownButton(activity,fonts,w,72,label).apply { textSizeOverride=37.8f }
            surface.place(b,x,599,w+8,80); b.setOnClickListener { click() }; return b
        }
        val preset=if(eq) button("Preset",66,266) {
            val slots=(0..8).toList()+dev.crown.headunit.headunit.DspEq.slots(hardware.sound).filter { it>=9 }
            openAction(ActionScreen("sound-preset","Sound preset",options=slots.map { names.getOrNull(it) ?: dev.crown.headunit.headunit.DspEq.slotName(it) },selected=slots.indexOf(hardware.sound.values[10]),args=listOf(hardware.dspRevision.toString())+slots.map { it.toString() }))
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
            preset?.displayLabel=names.getOrNull(s.values[10] ?: -1) ?: s.values[10]?.takeIf { it in dev.crown.headunit.headunit.DspEq.slots(s) }?.let { dev.crown.headunit.headunit.DspEq.slotName(it) } ?: "Preset"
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
        refreshNetwork={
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
