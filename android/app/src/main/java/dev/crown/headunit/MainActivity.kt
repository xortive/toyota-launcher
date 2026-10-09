package dev.crown.headunit

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Paint
import android.os.*
import android.provider.Settings
import android.view.View
import android.widget.Toast
import dev.crown.headunit.data.*
import dev.crown.headunit.model.*
import dev.crown.headunit.ui.*
import dev.crown.headunit.media.*
import java.util.ArrayDeque
import dev.crown.headunit.navigation.*

class MainActivity : Activity() {
    private val navigation=NavigationPath()
    private val actionTrail=ActionPath()
    private var actionView:ActionScreenView?=null
    private lateinit var fonts: CrownFonts
    private lateinit var source: VehicleSource
    private val feedback=FytFeedback()
    private var state=VehicleState.demo()
    private var page=Page.HOME
    private var live=false
    private var resumed=false
    private var connectionStatus="Demo · no vehicle connection"
    private val rawLog=ArrayDeque<String>()
    private val rawValues=mutableMapOf<Int,IntArray?>()
    private var statusLabel: CrownLabel?=null
    private var diagnosticLabel: CrownLabel?=null
    private var renderers=mutableListOf<(VehicleState)->Unit>()
    private lateinit var surface: CrownSurface
    private var refreshHomePhone:(()->Unit)?=null
    private var mediaPages:MediaPages?=null
    private var headunitPages:HeadunitPages?=null
    private var blankPreviousBrightness:Float?=null
    private val main=Handler(Looper.getMainLooper())
    private val refreshPhone=object:Runnable {
        override fun run() {
            refreshHomePhone?.invoke()
            if(resumed) main.postDelayed(this,1000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fonts=CrownFonts(this)
        MediaService.start(this)
        if(savedInstanceState==null) applyPreviewIntent(intent)
        source=mock()
        if (savedInstanceState!=null) page=runCatching { Page.valueOf(savedInstanceState.getString("page",Page.HOME.name)) }.getOrDefault(Page.HOME)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        if(savedInstanceState==null) {
            if(intent.getBooleanExtra("projection",false)) page=Page.PHONE_LINK
            previewPage(intent)?.let { page=it }
        }
        @Suppress("DEPRECATION")
        val savedActions=savedInstanceState?.getParcelableArrayList<Bundle>("action-path").orEmpty()
        actionTrail.addAll(savedActions.map { ActionScreen.restore(it) })
        navigation.restore(savedInstanceState?.getStringArrayList("navigation-path").orEmpty(),page)
        useLive(!EmulatorPreview.enabled)
    }
    override fun onResume() {
        super.onResume(); ClimateOsdService.setAppVisible(true); resumed=true; source.start()
        if(Settings.canDrawOverlays(this)) ClimateOsdService.start(this)
        if(!EmulatorPreview.enabled && dev.crown.headunit.projection.ProjectionService.stockDisabled(this)) dev.crown.headunit.projection.ProjectionService.start(this)
        main.removeCallbacks(refreshPhone); main.post(refreshPhone)
        if(page==Page.LAUNCHER_SETTINGS || page==Page.CONNECTIVITY) show(page)
        mediaPages?.attach(); headunitPages?.attach()

    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==41) mediaPages?.carPlayPermissionResult(grantResults.firstOrNull()==android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent); setIntent(intent)
        applyPreviewIntent(intent)
        val target=previewPage(intent) ?: if(intent.getBooleanExtra("projection",false)) Page.PHONE_LINK else Page.HOME
        actionTrail.clear(); navigation.reset(target); show(target)
    }
    override fun onPause() { ClimateOsdService.setAppVisible(false); resumed=false; headunitPages?.close(); mediaPages?.close(); main.removeCallbacks(refreshPhone); source.stop(); super.onPause() }
    override fun onDestroy() { headunitPages?.close(); mediaPages?.close(); (source as? FytVehicleSource)?.close(); super.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) { saveActionDraft(); outState.putParcelableArrayList("action-path",ArrayList(actionTrail.map { it.bundle() })); outState.putString("page",page.name); outState.putStringArrayList("navigation-path",ArrayList(navigation.snapshot.map { it.name })); super.onSaveInstanceState(outState) }
    @Deprecated("Legacy back dispatch remains compatible with CC3L Android builds")
    override fun onBackPressed() { navigateBack() }
    private fun navigateBack() {
        if(page==Page.INTERACTION) {
            saveActionDraft(); actionView=null
            if(actionTrail.previous()) { show(Page.INTERACTION); return }
            hideKeyboard()
        }
        if(page!=Page.HOME) show(navigation.back())
    }
    private fun saveActionDraft() { if(page==Page.INTERACTION && actionTrail.isNotEmpty()) actionView?.draft()?.let { actionTrail[actionTrail.lastIndex]=it } }
    private fun hideKeyboard() { getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(window.decorView.windowToken,0) }
    private fun openAction(screen:ActionScreen) {
        saveActionDraft(); actionView=null
        if(page!=Page.INTERACTION) actionTrail.clear()
        actionTrail.open(screen); show(Page.INTERACTION)
    }
    private fun finishAction() { actionTrail.clear(); hideKeyboard(); show(navigation.back()) }
    private fun submitAction(index:Int,value:String):String? {
        val screen=actionTrail.lastOrNull() ?: return "This screen is no longer available"
        val media=MediaRepository.get(this)
        if(media.policy.calling && (screen.action.startsWith("radio-") || screen.action in listOf("phone-device","phone-delete","phone-associate","phone-dial"))) return "Finish the call before changing this setting"
        when(screen.action) {
            "radio-band"->if(media.select(AudioSource.RADIO)) media.radioCommand(11,if(index<3)65536+index else index-3)
            "radio-autostore"->{ media.select(AudioSource.RADIO); media.radioCommand(10) }
            "radio-tune"->{
                val frequency=media.radio.directFrequency(value) ?: return "Enter a frequency within the band and channel spacing"
                media.select(AudioSource.RADIO); media.radioCommand(13,3,frequency)
            }
            "radio-region"->{ openAction(ActionScreen("radio-region-confirm","Change radio region","Tuning ranges and spacing will change.",options=listOf("Change"),args=listOf(index.toString()),confirm=true)); return null }
            "radio-region-confirm"->media.radioCommand(12,screen.args.first().toInt())
            "radio-sensitivity"->media.radioCommand(14,screen.args.first().toInt(),if(index==0)-1 else -2)
            "radio-programme"->media.radioCommand(21,index)
            "phone-device"->{
                val address=screen.args.first()
                if(index==1) { openAction(ActionScreen("phone-delete","Delete phone",screen.title,options=listOf("Delete"),args=listOf(address),confirm=true)); return null }
                if(media.bluetooth.address==address && media.bluetooth.linked) media.btCommand(13,1) else media.btText(24,address)
            }
            "phone-delete"->media.forget(screen.args.first())
            "phone-dial"->{
                if(!media.bluetooth.linked) return "Connect a Bluetooth phone first"
                media.btText(7,screen.args.first())
            }
            "phone-name"->{ if(value.isBlank() || value.length>64) return "Enter a name of 1–64 characters"; media.btText(19,value) }
            "phone-pin"->{ if(!value.matches(Regex("[0-9]{4,16}"))) return "Enter 4–16 digits"; media.btText(18,value) }
            "phone-microphone"->media.btText(23,index.toString())
            "phone-ring"->{ val n=value.toIntOrNull(); if(n==null || n !in 0..10) return "Enter a whole number from 0 to 10"; media.btCommand(30,n) }
            "phone-associate"->{ finishAction(); mediaPages?.chooseCarPlay(index==0); return null }
            "sound-preset"->dev.crown.headunit.headunit.HeadunitRepository.get(this).audio(2,index)
            "preview-scenario"->if(EmulatorPreview.enabled) media.previewScenario(EmulatorMedia.Scenario.entries[index])
            else->return "This setting is no longer available"
        }
        finishAction(); return null
    }
    private fun mock()=MockVehicleSource { update(it) }
    private fun update(next: VehicleState) { state=next; renderers.forEach { it(next) }; updateDiagnostics() }
    private fun act(action: VehicleAction) { source.act(action) }
    private fun useLive(enabled: Boolean) {
        source.stop(); (source as? FytVehicleSource)?.close()
        live=enabled; rawLog.clear(); rawValues.clear()
        state=if(enabled) VehicleState() else VehicleState.demo()
        connectionStatus=if(enabled) "Connecting to FYT" else "Demo · no vehicle connection"
        source=if(enabled) FytVehicleSource(applicationContext,feedback,{update(it)},{ message ->
            connectionStatus=message; updateDiagnostics()
        },{ code, values ->
            rawValues[code]=values?.clone()
            rawLog.addFirst("$code: ${values?.joinToString() ?: "no value"}")
            while(rawLog.size>40) rawLog.removeLast()
            updateDiagnostics()
        }) else mock()
        show(page)
        if(resumed) source.start()
    }
    private fun applyPreviewIntent(intent:Intent) {
        if(!EmulatorPreview.enabled) return
        intent.getStringExtra("preview-language")?.let { language ->
            if(language in listOf("en","ja")) getSharedPreferences("appearance",MODE_PRIVATE).edit().putBoolean("japanese-titles",language=="ja").apply()
        }
        intent.getStringExtra("preview-scenario")?.let { name ->
            dev.crown.headunit.media.EmulatorMedia.Scenario.entries.firstOrNull { it.name==name }?.let { MediaRepository.get(this).previewScenario(it) }
        }
    }
    private fun previewPage(intent:Intent):Page?=if(EmulatorPreview.enabled) intent.getStringExtra("preview-page")?.let { runCatching { Page.valueOf(it) }.getOrNull() } else null
    private fun japaneseTitles()=getSharedPreferences("appearance",MODE_PRIVATE).getBoolean("japanese-titles",true)
    private fun title(english:String,japanese:String)=if(japaneseTitles()) japanese else english
    private fun show(next: Page,tab:Boolean=false) {
        if(next==Page.HEADUNIT_AUDIO) { show(Page.EQUALIZER,tab); return }
        if(next==Page.INTERACTION && actionTrail.isEmpty()) { show(navigation.back()); return }
        saveActionDraft(); actionView=null
        navigation.open(next,tab)
        blankPreviousBrightness?.let { old -> window.attributes=window.attributes.apply { screenBrightness=old }; blankPreviousBrightness=null }
        android.util.Log.i("CrownNavigation","Show $next")
        headunitPages?.close(); mediaPages?.close(); mediaPages=null; headunitPages=null
        page=next; renderers=mutableListOf(); diagnosticLabel=null; statusLabel=null; refreshHomePhone=null
        surface=CrownSurface(this,hasHeader=page!=Page.HOME)
        if(page!=Page.PROJECTION && page!=Page.HOME) header(when(page) { Page.HOME -> title("Crown","クラウン"); Page.CLIMATE -> title("Climate","エアコン"); Page.APPS -> title("Apps","アプリ"); Page.HEADUNIT_AUDIO -> title("Audio","オーディオ"); Page.EQUALIZER -> title("Audio","オーディオ"); Page.SOUND_FIELD -> title("Audio","オーディオ"); Page.SOURCE_LEVELS -> title("Source levels","音量バランス"); Page.SUBWOOFER -> title("Audio","オーディオ"); Page.DISPLAY_SETTINGS -> title("Display","ディスプレイ"); Page.CONNECTIVITY -> title("Connectivity","接続"); Page.SETTINGS -> title("Settings","設定"); Page.LAUNCHER_SETTINGS -> title("Launcher settings","ランチャー設定"); Page.VEHICLE_SETTINGS -> title("Audio","オーディオ"); Page.DIAGNOSTICS -> title("Diagnostics","診断"); Page.INTERACTION -> actionTrail.last().title.uppercase(java.util.Locale.ROOT); Page.RADIO -> title("Radio","ラジオ"); Page.RADIO_SETTINGS -> title("Radio settings","ラジオ設定"); Page.PHONE_LINK -> title("Link Phone","スマートフォン"); Page.BT_SETTINGS -> title("Phone settings","電話設定"); Page.BT_MUSIC -> title("Bluetooth audio","Bluetoothオーディオ"); Page.BT_DEVICES -> title("Select phone","電話機選択"); Page.BT_PHONE -> title("Telephone","電話"); Page.BT_CONTACTS -> title("Phone book","電話帳"); Page.BT_RECENTS -> title("Call log","履歴"); else -> "" })
        if(page in listOf(Page.EQUALIZER,Page.SOUND_FIELD,Page.VEHICLE_SETTINGS,Page.SUBWOOFER))
            AudioTabs.place(this,surface,fonts,page.name) { show(Page.valueOf(it),tab=true) }
        when(page) {
            Page.HEADUNIT_AUDIO, Page.EQUALIZER, Page.SOUND_FIELD, Page.SOURCE_LEVELS, Page.SUBWOOFER, Page.DISPLAY_SETTINGS, Page.CONNECTIVITY -> { headunitPages=HeadunitPages(this,surface,fonts,page.name,{ show(Page.valueOf(it)) },::blankScreen,::openAction).also { it.build(); it.attach() } }
            Page.INTERACTION -> { actionView=ActionScreenView(this,surface,fonts,actionTrail.last(),::submitAction,::navigateBack).also { it.build() } }
            Page.HOME -> home()
            Page.RADIO, Page.RADIO_SETTINGS, Page.PHONE_LINK, Page.BT_MUSIC, Page.BT_DEVICES, Page.BT_PHONE, Page.BT_CONTACTS, Page.BT_RECENTS, Page.BT_SETTINGS -> {
                mediaPages=MediaPages(this,surface,fonts,page.name,{ show(Page.valueOf(it)) },::navigateBack,{ show(Page.valueOf(it),tab=true) },::openAction).also { it.build(); it.attach() }
                strip()
            }
            Page.PROJECTION -> { surface.place(if(EmulatorPreview.enabled) ProjectionPreviewView(this) { show(Page.HOME) } else ProjectionHostView(this),0,0,1280,632); strip() }
            Page.APPS -> { appDrawer(); strip() }; Page.CLIMATE -> climate(); Page.SETTINGS -> settings(); Page.LAUNCHER_SETTINGS -> launcherSettings(); Page.VEHICLE_SETTINGS -> vehicleSettings(); Page.DIAGNOSTICS -> diagnostics()
        }
        if(page==Page.DIAGNOSTICS) statusLabel=label(connectionStatus,66,668,1148,30,18f)
        setContentView(surface)
        renderers.forEach { it(state) }; updateDiagnostics()
    }
    private fun header(title: String) {
        if(page!=Page.HOME) button("",24,9,80,72,R.drawable.climate_back,flat=true,description="Back") { navigateBack() }
        if(page!=Page.HOME) label(if(page==Page.PHONE_LINK || page.name.startsWith("BT_")) title.uppercase(java.util.Locale.ROOT) else title,120,9,if(page.name.startsWith("BT_") || page==Page.INTERACTION) 1000 else 330,72,if(page==Page.LAUNCHER_SETTINGS || page==Page.INTERACTION) 36f else 40f,gradient=true).setOnLongClickListener { show(Page.DIAGNOSTICS); true }
        if(page==Page.CLIMATE) {
            label(title("Outside","外気温"),480,9,98,72,if(japaneseTitles()) 28f else 26f)
            val outside=AmbientReadout(this,fonts,210,72)
            surface.place(outside,590,9,210,72)
            renderers.add { outside.celsius=it.outsideCelsius }
        }
        if(page!=Page.HOME && page!=Page.PHONE_LINK && page!=Page.PROJECTION && page!=Page.INTERACTION && !page.name.startsWith("BT_")) button("",1176,9,80,72,R.drawable.climate_smartphone,flat=true,description="Choose phone connection") { show(Page.PHONE_LINK) }
    }
    private fun strip() {
        val view=ClimateStripView(this,::act,{ show(Page.HOME) }) { expanded ->
            surface.moveClimateStrip(if(expanded) 544 else 632,if(expanded) 176 else 88)
        }
        surface.place(view,0,632,1280,88)
        renderers.add { view.update(it,source.writable,(source as? FytVehicleSource)?.airflowWritable ?: source.writable) }
    }
    private fun home() {
        val outside=AmbientReadout(this,fonts,420,52,40f).apply { dropShadow=true }
        surface.place(outside,430,46,420,52)
        renderers.add { outside.celsius=it.outsideCelsius }
        val clock=android.widget.TextClock(this).apply {
            format12Hour="h:mm"; format24Hour="HH:mm"; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,83.2f); typeface=fonts.tabular
            setShadowLayer(.01f,4f,4f,CrownPalette.shadow)
            setTextColor(CrownPalette.cream); gravity=android.view.Gravity.CENTER; includeFontPadding=false
        }
        surface.place(clock,430,86,420,136)
        label(java.text.SimpleDateFormat("EEE d MMM yy",java.util.Locale.ENGLISH).format(java.util.Date()).uppercase(java.util.Locale.ROOT),430,210,420,44,28.8f,align=Paint.Align.CENTER).apply { dropShadow=true }
        fun tile(name:String,column:Int,row:Int,click:()->Unit)=button(name,164+331*column,297+204*row,281,154,click=click)
        val noPhone=button("Link Phone",164,297,612,154) { show(Page.PHONE_LINK) }
        val linkedPhone=tile("BT AUDIO",0,0) {
            val media=MediaRepository.get(this)
            when {
                media.projectionConnected->show(Page.PROJECTION)
                media.bluetooth.phone.active->show(Page.BT_PHONE)
                media.choosePhone(PhoneMode.BLUETOOTH)->show(Page.BT_MUSIC)
            }
        }
        val linkPhone=tile("Link Phone",1,0) { show(Page.PHONE_LINK) }
        tile("Climate",2,0) { show(Page.CLIMATE) }
        tile("Apps",0,1) { show(Page.APPS) }
        tile("Radio",1,1) {
            if(MediaRepository.get(this).select(AudioSource.RADIO)) show(Page.RADIO) else toast("Finish the call before changing audio source")
        }
        tile("Settings",2,1) { show(Page.SETTINGS) }
        refreshHomePhone={
            val media=MediaRepository.get(this)
            val connected=media.projectionConnected || media.bluetooth.linked || media.bluetooth.musicConnected
            noPhone.visibility=if(connected)View.GONE else View.VISIBLE
            linkedPhone.visibility=if(connected)View.VISIBLE else View.GONE
            linkPhone.visibility=if(connected)View.VISIBLE else View.GONE
            linkedPhone.displayLabel=if(media.projectionConnected)media.phoneLabel() else "BT AUDIO"
            linkedPhone.contentDescription=if(media.projectionConnected) "Open ${media.phoneLabel()}" else "Open Bluetooth audio"
        }
        refreshHomePhone?.invoke()
    }
    private fun appDrawer() {
        val entries=packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .filter { it.activityInfo.packageName!=packageName && it.activityInfo.packageName!="com.syu.carlink" }
            .distinctBy { android.content.ComponentName(it.activityInfo.packageName,it.activityInfo.name) }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase(java.util.Locale.getDefault()) }
        val scroll=android.widget.ScrollView(this).apply {
            isFillViewport=true; clipChildren=true; clipToPadding=true; CrownControlStyle.scroll(this)
            setPadding(0,8,8,8)
        }
        val grid=android.widget.GridLayout(this).apply { columnCount=6 }
        entries.forEach { entry ->
            val title=entry.loadLabel(packageManager).toString()
            val tile=android.widget.LinearLayout(this).apply {
                orientation=android.widget.LinearLayout.VERTICAL
                gravity=android.view.Gravity.CENTER
                setPadding(12,12,20,20)
                isClickable=true; isFocusable=true; contentDescription="Open $title"
                background=CrownControlStyle.row()
            }
            tile.addView(android.widget.ImageView(this).apply {
                setImageDrawable(entry.loadIcon(packageManager))
                scaleType=android.widget.ImageView.ScaleType.FIT_CENTER
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },android.widget.LinearLayout.LayoutParams(64,64))
            tile.addView(android.widget.TextView(this).apply {
                text=title; typeface=fonts.light; setTextColor(CrownPalette.cream)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,20f)
                gravity=android.view.Gravity.CENTER; maxLines=2
                ellipsize=android.text.TextUtils.TruncateAt.END
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },android.widget.LinearLayout.LayoutParams(-1,64))
            tile.setOnClickListener {
                val info=entry.activityInfo
                if(info.packageName=="com.syu.radio") { if(MediaRepository.get(this).select(AudioSource.RADIO)) show(Page.RADIO); return@setOnClickListener }
                if(info.packageName=="com.syu.eq") { show(Page.HEADUNIT_AUDIO); return@setOnClickListener }
                if(info.packageName=="com.syu.bt") { show(Page.BT_MUSIC); return@setOnClickListener }
                runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(android.content.ComponentName(info.packageName,info.name))) }
                    .onFailure { toast("Unable to open $title") }
            }
            grid.addView(tile,android.widget.GridLayout.LayoutParams().apply {
                width=174; height=168; setMargins(8,8,8,8)
            })
        }
        scroll.addView(grid)
        val viewport=CrownScrollViewport(this,scroll)
        surface.place(viewport,66,106,1148,510)
    }
    private fun climate() {
        temperatureGroup(true,66)
        temperatureGroup(false,726)
        val dual=button("DUAL",66,299,167,116,indicator=true,hardware=true) { act(VehicleAction.Toggle(ToggleControl.DUAL)) }
        val ac=button("A / C",253,299,167,116,indicator=true,hardware=true) { act(VehicleAction.Toggle(ToggleControl.AC)) }
        renderers.add { dual.selectedState=it.dual==true; ac.selectedState=it.ac==true; dual.actionAvailable=source.writable && it.dual!=null; ac.actionAvailable=source.writable && it.ac!=null }
        val modes=listOf(Airflow.FACE to R.drawable.climate_face,Airflow.FACE_FEET to R.drawable.climate_face_feet,Airflow.FEET to R.drawable.climate_feet,Airflow.FEET_WINDSHIELD to R.drawable.climate_feet_defrost)
        for ((index,entry) in modes.withIndex()) {
            val b=button("",440+index*198,299,178,116,entry.second,hardware=true,description="Airflow ${entry.first.name.lowercase().replace('_',' ')}") { act(VehicleAction.SelectAirflow(entry.first)) }
            renderers.add { b.selectedState=it.airflow==entry.first; b.actionAvailable=if(live) (source as? FytVehicleSource)?.airflowWritable==true else source.writable }
        }
        surface.place(FanDivider(this),180,455,920,50)
        for ((index,level) in listOf(1,2,3,4,7).withIndex()) {
            val name=when(level) { 1 -> "LO"; 3 -> "M"; 7 -> "HI"; else -> "" }
            val b=button(name,66+index*234,545,210,105,if(name.isEmpty()) R.drawable.climate_step else null,hardware=true,description="Fan speed $level") { act(VehicleAction.SelectFan(level)) }
            renderers.add { b.selectedState=it.fan==level; b.actionAvailable=source.writable && it.fan!=null }
        }
    }
    private fun temperatureGroup(passenger: Boolean, x: Int) {
        val zone=if(passenger) "Passenger" else "Driver"
        val down=button("",x,133,96,106,R.drawable.climate_temperature_down,hardware=true,description="Decrease $zone temperature") { act(VehicleAction.TemperatureStep(passenger,-1)) }
        val display=TemperatureReadout(this,fonts)
        surface.place(display,x+116,133,264,114)
        val up=button("",x+392,133,96,106,R.drawable.climate_temperature_up,hardware=true,description="Increase $zone temperature") { act(VehicleAction.TemperatureStep(passenger,1)) }
        renderers.add {
            val temp=if(passenger) it.passenger else it.driver
            display.value=TemperatureDisplay.label(this,temp); display.contentDescription="$zone temperature ${TemperatureDisplay.label(this,temp)}"
            down.actionAvailable=source.writable && temp!=Temperature.Unknown && temp!=Temperature.Low
            up.actionAvailable=source.writable && temp!=Temperature.Unknown && temp!=Temperature.High
        }
    }
    private fun vehicleSettings() {
        val tones=listOf(AmpSetting.BASS,AmpSetting.MID,AmpSetting.TREBLE)
        val sound=SoundSettingsLayout(this,surface,fonts,{
            tones.filter { state.amplifier.getValue(it).current!=null }.forEach { act(VehicleAction.SetAmplifier(it,it.neutral)) }
            listOf(AmpSetting.BALANCE,AmpSetting.FADE).filter { state.amplifier.getValue(it).current!=null }.forEach { act(VehicleAction.SetAmplifier(it,it.neutral)) }
        },{ id,value -> act(VehicleAction.SetAmplifier(AmpSetting.entries[id],value)) },{ balance,fade ->
            if(state.amplifier.getValue(AmpSetting.BALANCE).current!=balance) act(VehicleAction.SetAmplifier(AmpSetting.BALANCE,balance))
            if(state.amplifier.getValue(AmpSetting.FADE).current!=fade) act(VehicleAction.SetAmplifier(AmpSetting.FADE,fade))
        })
        renderers.add { s -> sound.update(tones.map { SoundTone(it.ordinal,if(it==AmpSetting.TREBLE) "TREB" else it.name,it.minimum,it.maximum,it.neutral,s.amplifier.getValue(it).current) },
            source.writable,s.amplifier.getValue(AmpSetting.BALANCE).current,s.amplifier.getValue(AmpSetting.FADE).current,14) }
        label("VOLUME",180,600,324,28,24f,align=Paint.Align.CENTER)
        val down=button("−",66,609,84,64,hardware=true,description="Lower amplifier volume") {
            if(state.amplifier.getValue(AmpSetting.VOLUME).current?.let { it<40 }==true)
                act(VehicleAction.AmplifierStep(AmpSetting.VOLUME,-1))
        }
        val volumeBar=AmplifierVolumeBar(this)
        surface.place(volumeBar,180,609,324,72)
        val up=button("+",534,609,84,64,hardware=true,description="Raise amplifier volume") { act(VehicleAction.AmplifierStep(AmpSetting.VOLUME,1)) }
        val asl=button("ASL",668,599,208,72,indicator=true,hardware=true,description="Automatic Sound Levelizer") { act(VehicleAction.Asl(state.asl!=true)) }
        button("Source level",904,599,310,72) { show(Page.SOURCE_LEVELS) }
        renderers.add { s ->
            val volume=s.amplifier.getValue(AmpSetting.VOLUME)
            volumeBar.value=volume.current
            down.actionAvailable=source.writable && volume.current!=null && volume.current<40 && volume.adjusted(-1,AmpSetting.VOLUME)!=volume.current
            up.actionAvailable=source.writable && volume.current!=null && volume.adjusted(1,AmpSetting.VOLUME)!=volume.current
            asl.selectedState=s.asl==true; asl.actionAvailable=source.writable && s.asl!=null
        }
    }
    private fun settings() {
        button("Audio",100,150,500,110) { show(Page.EQUALIZER) }
        button("Display",680,150,500,110) { show(Page.DISPLAY_SETTINGS) }
        button("Connectivity",100,305,500,110) { show(Page.CONNECTIVITY) }
        button("Launcher settings",680,305,500,110) { show(Page.LAUNCHER_SETTINGS) }
        button("Android settings",100,460,1080,110) { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }.onFailure { toast("Settings app unavailable") } }
    }
    private fun blankScreen() {
        headunitPages?.close(); mediaPages?.close()
        blankPreviousBrightness=window.attributes.screenBrightness
        window.attributes=window.attributes.apply { screenBrightness=0.001f }
        setContentView(View(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK); contentDescription="Screen off; tap to return"; isClickable=true
            setOnClickListener { show(page) }
        })
    }
    private fun launcherSettings() {
        val rows=android.widget.LinearLayout(this).apply { orientation=android.widget.LinearLayout.VERTICAL }
        fun information(name:String,detail:String) = SettingsRow(this,fonts,name,detail,boxed=false).also { rows.addView(it) }
        fun navigation(name:String,detail:String,click:()->Unit) {
            SettingsRow(this,fonts,name,detail).also { rows.addView(it); it.navigation(click) }
        }
        fun toggle(name:String,detail:String,value:()->Boolean,save:(Boolean)->Unit) {
            val r=SettingsRow(this,fonts,name,detail); rows.addView(r)
            lateinit var button:CrownButton
            fun refresh() { button.selectedState=value() }
            button=r.toggle(fonts) { save(!value()); refresh() }; refresh()
        }
        if(EmulatorPreview.enabled) navigation("Preview scenario",MediaRepository.get(this).previewScenario?.title ?: "Bluetooth music") {
            val options=EmulatorMedia.Scenario.entries
            openAction(ActionScreen("preview-scenario","Preview scenario",options=options.map { it.title },selected=options.indexOf(MediaRepository.get(this).previewScenario)))
        }
        val overlayAllowed=Settings.canDrawOverlays(this)
        navigation("Display over other apps",if(overlayAllowed) "Enabled in Android settings" else "Enable this permission in Android settings first") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,android.net.Uri.parse("package:$packageName")))
        }
        val language=SettingsRow(this,fonts,"Title language","Page headings and outside temperature"); rows.addView(language)
        listOf("English" to false,"日本語" to true).forEach { (name,japanese) ->
            val choice=CrownButton(this,fonts,180,64,name).apply { textSizeOverride=37.8f; selectedState=japaneseTitles()==japanese }
            language.addView(choice,android.widget.LinearLayout.LayoutParams(188,72).apply { leftMargin=12 })
            choice.setOnClickListener {
                getSharedPreferences("appearance",MODE_PRIVATE).edit().putBoolean("japanese-titles",japanese).apply()
                show(Page.LAUNCHER_SETTINGS)
            }
        }
        val temperatureUnits=SettingsRow(this,fonts,"Temperature units","Climate controls and outside temperature"); rows.addView(temperatureUnits)
        listOf("°C" to TemperatureUnit.CELSIUS,"°F" to TemperatureUnit.FAHRENHEIT).forEach { (name,unit) ->
            val choice=CrownButton(this,fonts,180,64,name).apply { textSizeOverride=37.8f; selectedState=TemperatureDisplay.unit(this@MainActivity)==unit }
            temperatureUnits.addView(choice,android.widget.LinearLayout.LayoutParams(188,72).apply { leftMargin=12 })
            choice.setOnClickListener { TemperatureDisplay.setUnit(this,unit); show(Page.LAUNCHER_SETTINGS) }
        }
        if(overlayAllowed) {
            toggle("Volume popup","Show volume controls over apps and phone projection",
                { dev.crown.headunit.headunit.VolumeOverlay.enabled(this) },{ dev.crown.headunit.headunit.VolumeOverlay.setEnabled(this,it) })
            toggle("Climate popup","Show climate controls over other apps",
                { ClimateOsdService.enabled(this) },{ ClimateOsdService.setEnabled(this,it) })
            toggle("Bluetooth call popup","Bluetooth calls only; phone projection handles its own calls",
                { ClimateOsdService.phoneEnabled(this) },{ ClimateOsdService.setPhoneEnabled(this,it) })
        }
        val selected=packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName==packageName
        if(selected) information("Default launcher","Toyota Launcher is your Home app")
        else navigation("Default launcher","Choose your Home app") { chooseHome() }
        val scroll=android.widget.ScrollView(this).apply {
            clipChildren=true; clipToPadding=true; CrownControlStyle.scroll(this)
            addView(rows,android.widget.FrameLayout.LayoutParams(-1,-2))
        }
        val viewport=CrownScrollViewport(this,scroll)
        surface.place(viewport,66,116,1148,568)
    }
    private fun chooseHome() {
        if(Build.VERSION.SDK_INT>=29) {
            val roles=getSystemService(android.app.role.RoleManager::class.java)
            if(roles.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)) {
                if(roles.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) { toast("Toyota Launcher is already your Home app"); return }
                if(runCatching { startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME),17) }.isSuccess) return
            }
        }
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { toast("Choose Toyota Launcher as the default Home app in Android settings") }
    }
    private fun diagnostics() {
        button(if(live) "USE DEMO" else "CONNECT FYT",66,120,260,76) { useLive(!live) }
        button("COPY REPORT",346,120,260,76) { copyReport() }
        button(if(feedback.unit==TemperatureUnit.CELSIUS) "CALLBACK °C" else "CALLBACK °F",626,120,260,76) {
            feedback.unit=if(feedback.unit==TemperatureUnit.CELSIUS) TemperatureUnit.FAHRENHEIT else TemperatureUnit.CELSIUS
            reinterpret(); show(Page.DIAGNOSTICS)
        }
        button("SWAP SIDES",906,120,260,76,indicator=true) {
            feedback.reverseSides=!feedback.reverseSides; reinterpret(); show(Page.DIAGNOSTICS)
        }.selectedState=feedback.reverseSides
        label("${Build.MANUFACTURER} ${Build.MODEL} · API ${Build.VERSION.SDK_INT} · ${resources.displayMetrics.widthPixels}×${resources.displayMetrics.heightPixels}",66,220,1148,40,24f)
        val packages=listOf("com.syu.ms","com.syu.canbus","com.syu.carlink")
        packages.forEachIndexed { i,pkg -> label(packageInfo(pkg),66,272+i*40,1148,36,20f) }
        diagnosticLabel=label("",66,402,1148,42,22f)
        label("IS300 event controls use vehicle feedback; no settings are sent on reconnect.",66,453,1148,36,22f)
        label("Phone receiver: ${if(dev.crown.headunit.projection.ProjectionService.stockDisabled(this)) "stock Car Link disabled" else "one-time ADB setup needed"}",66,493,1148,36,22f)
        label("Navigation prompt adjustment is unverified and hidden; details in Copy report.",66,533,1148,36,22f)
        button("Climate popup",66,599,500,64,indicator=true,description="Climate popup") {
            if(!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,android.net.Uri.parse("package:$packageName")))
            } else {
                ClimateOsdService.setEnabled(this,!ClimateOsdService.enabled(this)); show(Page.DIAGNOSTICS)
            }
        }.selectedState=ClimateOsdService.enabled(this)
        button("Bluetooth call popup",626,599,500,64,indicator=true,description="Bluetooth call popup") {
            if(!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,android.net.Uri.parse("package:$packageName")))
            else { ClimateOsdService.setPhoneEnabled(this,!ClimateOsdService.phoneEnabled(this)); show(Page.DIAGNOSTICS) }
        }.selectedState=ClimateOsdService.phoneEnabled(this)
    }
    private fun reinterpret() {
        var next=VehicleState()
        for ((code,values) in rawValues) next=feedback.apply(next,code,values)
        if(live) update(next)
    }
    private fun updateDiagnostics() {
        statusLabel?.value=connectionStatus
        diagnosticLabel?.value="Profile ${state.profileId ?: "—"} · ${rawLog.firstOrNull() ?: "No vehicle callback received"}"
    }
    @Suppress("DEPRECATION")
    private fun packageInfo(name: String): String = try {
        val info=packageManager.getPackageInfo(name,0)
        val code=if(Build.VERSION.SDK_INT>=28) info.longVersionCode else info.versionCode.toLong()
        "$name · ${info.versionName} ($code)"
    } catch (_: Exception) { "$name · not installed / not visible" }
    private fun copyReport() {
        val report=buildString {
            appendLine("Crown 0.1.0 · $connectionStatus")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL} · API ${Build.VERSION.SDK_INT} · build ${Build.DISPLAY}")
            appendLine("Panel ${resources.displayMetrics.widthPixels}x${resources.displayMetrics.heightPixels}")
            for(p in listOf("com.syu.ms","com.syu.canbus","com.syu.carlink","com.syu.settings")) appendLine(packageInfo(p))
            appendLine("Profile ${state.profileId}; callback unit ${feedback.unit}; swap ${feedback.reverseSides}")
            appendLine("State: $state")
            val sound=dev.crown.headunit.headunit.HeadunitRepository.get(this@MainActivity).sound
            appendLine("Headunit sound: $sound")
            appendLine("Navigation prompt level (module 4 callback 16): ${sound.values[16]}; audible effect unverified in installed firmware, hidden from everyday settings.")
            appendLine("Phone projection shares FYT player trim 6. Native navigation uses trim 7; projection prompt mixing remains unverified.")
            appendLine("Raw callbacks (newest first):")
            rawLog.forEach { appendLine(it) }
            appendLine("Writes only follow explicit UI actions. No profile change or startup writes.")
        }
        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Crown diagnostics",report))
        toast("Report copied")
    }
    private fun openPackage(name: String) {
        val intent=packageManager.getLaunchIntentForPackage(name)
        if(intent==null) { toast("$name is not installed or has no launcher activity"); return }
        try { startActivity(intent) } catch (_: ActivityNotFoundException) { toast("Unable to open $name") } catch (_: SecurityException) { toast("Head unit denied access to $name") }
    }
    private fun toast(message: String) { Toast.makeText(this,message,Toast.LENGTH_LONG).show() }
    private fun button(text: String,x: Int,y: Int,w: Int,h: Int,icon: Int?=null,indicator: Boolean=false,flat: Boolean=false,hardware: Boolean=false,description: String=text,click: ()->Unit): CrownButton {
        val view=CrownButton(this,fonts,w,h,text,icon,indicator,flat,description).apply { if(page in listOf(Page.HOME,Page.SETTINGS,Page.LAUNCHER_SETTINGS,Page.VEHICLE_SETTINGS,Page.DIAGNOSTICS)) { textSizeOverride=37.8f } }
        view.isEnabled=!hardware || source.writable
        view.setOnClickListener { click() }
        surface.place(view,x,y,w+8,h+8)
        return view
    }
    private fun label(text: String,x: Int,y: Int,w: Int,h: Int,size: Float=26f,numeric: Boolean=false,gradient: Boolean=false,align: Paint.Align=Paint.Align.LEFT): CrownLabel {
        val view=CrownLabel(this,fonts,w,h,text,size,numeric,gradient,align)
        surface.place(view,x,y,w,h)
        return view
    }
}
