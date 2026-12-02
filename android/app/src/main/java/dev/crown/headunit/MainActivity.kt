package dev.crown.headunit

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.View
import dev.crown.headunit.data.*
import dev.crown.headunit.media.EmulatorMedia
import dev.crown.headunit.media.MediaRepository
import dev.crown.headunit.media.MediaService
import dev.crown.headunit.model.VehicleState
import dev.crown.headunit.navigation.*
import dev.crown.headunit.projection.ProjectionService
import dev.crown.headunit.ui.*

/**
 * The launcher's only activity and its page router. It keeps the navigation path, the stack of open
 * action screens and the vehicle connection, and [show] rebuilds the screen for a page from its
 * [PageSpec]: header, tab row, page content and climate strip.
 */
class MainActivity : Activity(),PageHost {
    private val navigation=NavigationPath()
    private val actionTrail=ActionPath()
    private var actionPage:ActionPage?=null
    private lateinit var crownFonts:CrownFonts
    private lateinit var source:VehicleSource
    private lateinit var crownSurface:CrownSurface
    private var state=VehicleState.demo()
    private var page=Page.HOME
    private var live=false
    private var resumed=false
    @Volatile private var current:CrownPage?=null
    private var titleLabel:CrownLabel?=null
    private val tasks by lazy { listOf(RadioTasks(this),PhoneTasks(this) { same -> (current as? MediaPages)?.chooseCarPlay(same) },DspTasks(this),LauncherTasks(this)) }

    override val activity:Activity get()=this
    override val surface get()=crownSurface
    override val fonts get()=crownFonts
    override val vehicle get()=source
    override val vehicleState get()=state
    override val liveVehicle get()=live
    override fun useLiveVehicle(enabled:Boolean)=useLive(enabled)
    override fun navigate(page:Page,tab:Boolean)=show(page,tab)
    override fun back()=navigateBack()
    override fun open(screen:ActionScreen)=openAction(screen)
    override fun showing(page:CrownPage)=current===page
    override fun updateTitle() {
        val label=titleLabel ?: return
        val text=headerTitle(current ?: return)
        if(label.value!=text) label.value=text
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        crownFonts=CrownFonts(this)
        MediaService.start(this)
        if(savedInstanceState==null) applyPreviewIntent(intent)
        source=mock()
        if (savedInstanceState!=null) page=runCatching { Page.valueOf(savedInstanceState.getString("page",Page.HOME.name)) }.getOrDefault(Page.HOME)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        if(savedInstanceState==null) {
            if(intent.getBooleanExtra("projection",false)) page=Page.PHONE_LINK
            previewPage(intent)?.let { page=it }
            if(intent.getBooleanExtra("returnHome",false))page=Page.HOME
            else if(intent.getBooleanExtra("openProjection",false))page=Page.PROJECTION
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
        if(!EmulatorPreview.enabled && ProjectionService.stockDisabled(this)) ProjectionService.start(this)
        if(page==Page.LAUNCHER_SETTINGS || page==Page.CONNECTIVITY) show(page)
        current?.attach()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        current?.permissionResult(requestCode,grantResults.firstOrNull()==PackageManager.PERMISSION_GRANTED)
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent); setIntent(intent)
        applyPreviewIntent(intent)
        val target=if(intent.getBooleanExtra("returnHome",false))Page.HOME else if(intent.getBooleanExtra("openProjection",false))Page.PROJECTION else previewPage(intent) ?: if(intent.getBooleanExtra("projection",false)) Page.PHONE_LINK else Page.HOME
        actionTrail.clear(); navigation.reset(target); show(target)
    }
    override fun onPause() { ClimateOsdService.setAppVisible(false); resumed=false; current?.close(); source.stop(); super.onPause() }
    override fun onDestroy() { current?.close(); source.stop(); super.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) { saveActionDraft(); outState.putParcelableArrayList("action-path",ArrayList(actionTrail.map { it.bundle() })); outState.putString("page",page.name); outState.putStringArrayList("navigation-path",ArrayList(navigation.snapshot.map { it.name })); super.onSaveInstanceState(outState) }
    @Deprecated("Legacy back dispatch remains compatible with CC3L Android builds")
    override fun onBackPressed() { navigateBack() }
    private fun navigateBack() {
        if(page==Page.INTERACTION) {
            saveActionDraft(); actionPage=null
            if(actionTrail.previous()) { show(Page.INTERACTION); return }
            hideKeyboard()
        }
        if(page!=Page.HOME) show(navigation.back())
    }
    private fun saveActionDraft() { if(page==Page.INTERACTION && actionTrail.isNotEmpty()) actionPage?.draft()?.let { actionTrail[actionTrail.lastIndex]=it } }
    private fun hideKeyboard() { getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(window.decorView.windowToken,0) }
    private fun openAction(screen:ActionScreen) {
        saveActionDraft(); actionPage=null
        if(page!=Page.INTERACTION) actionTrail.clear()
        actionTrail.open(screen); show(Page.INTERACTION)
    }
    private fun finishAction() { actionTrail.clear(); hideKeyboard(); show(navigation.back()) }
    private fun submitAction(index:Int,value:String):String? {
        val screen=actionTrail.lastOrNull() ?: return "This screen is no longer available"
        return when(val result=tasks.firstNotNullOfOrNull { it.submit(screen,index,value) } ?: TaskResult.Error("This setting is no longer available")) {
            is TaskResult.Done->{ finishAction(); result.then?.invoke(); null }
            is TaskResult.Open->{ openAction(result.screen); null }
            is TaskResult.Error->result.message
        }
    }
    private fun mock()=MockVehicleSource { update(it) }
    private fun update(next: VehicleState) { state=next; current?.render(next); current?.diagnosticsChanged() }
    private fun useLive(enabled: Boolean) {
        source.stop()
        live=enabled
        source=if(enabled) VehicleRepository.get(this).let { vehicle ->
            state=vehicle.state
            LiveVehicleSource(vehicle,::update) { current?.diagnosticsChanged() }
        } else mock().also { state=VehicleState.demo() }
        show(page)
        if(resumed) source.start()
    }
    private fun applyPreviewIntent(intent:Intent) {
        if(!EmulatorPreview.enabled) return
        MediaRepository.get(this).freezePreviewUpdates(intent.getBooleanExtra("preview-freeze",false))
        intent.getStringExtra("preview-language")?.let { language ->
            if(language in listOf("en","ja")) TitleLanguage.setJapanese(this,language=="ja")
        }
        intent.getStringExtra("preview-scenario")?.let { name ->
            EmulatorMedia.Scenario.entries.firstOrNull { it.name==name }?.let { MediaRepository.get(this).previewScenario(it) }
        }
        if(intent.getBooleanExtra("preview-radio-failure",false))MediaRepository.get(this).previewRadioFailure()
    }
    private fun previewPage(intent:Intent):Page?=if(EmulatorPreview.enabled) intent.getStringExtra("preview-page")?.let { runCatching { Page.valueOf(it) }.getOrNull() } else null
    private fun createPage(page:Page):CrownPage=when(page) {
        Page.HOME->HomePage(this)
        Page.APPS->AppsPage(this)
        Page.PROJECTION->ProjectionPage(this)
        Page.CLIMATE->ClimatePage(this)
        Page.SETTINGS->SettingsPage(this)
        Page.LAUNCHER_SETTINGS->LauncherSettingsPage(this)
        Page.VEHICLE_SETTINGS->VehicleSettingsPage(this)
        Page.DIAGNOSTICS->DiagnosticsPage(this)
        Page.INTERACTION->ActionPage(this,actionTrail.last(),::submitAction).also { actionPage=it }
        Page.PHONE_LINK,Page.NOW_PLAYING,Page.RADIO,Page.RADIO_SETTINGS,Page.BT_MUSIC,Page.BT_DEVICES,Page.BT_PHONE,Page.BT_CONTACTS,Page.BT_RECENTS,Page.BT_SETTINGS->MediaPages(this,page)
        Page.HEADUNIT_AUDIO,Page.EQUALIZER,Page.SOUND_FIELD,Page.SOURCE_LEVELS,Page.SUBWOOFER,Page.DSP_SETTINGS,Page.DISPLAY_SETTINGS,Page.CONNECTIVITY->HeadunitPages(this,page)
    }
    private fun show(next: Page,tab:Boolean=false) {
        if(next==Page.HEADUNIT_AUDIO) { show(Page.EQUALIZER,tab); return }
        if(next==Page.INTERACTION && actionTrail.isEmpty()) { show(navigation.back()); return }
        saveActionDraft(); actionPage=null
        navigation.open(next,tab)
        android.util.Log.i("CrownNavigation","Show $next")
        current?.close(); current=null; titleLabel=null
        page=next
        val spec=page.spec
        crownSurface=CrownSurface(this,hasHeader=page!=Page.HOME)
        val view=createPage(page).also { current=it }
        if(spec.header) header(view,spec)
        if(spec.tabs==TabGroup.AUDIO) AudioTabs.place(this,surface,fonts,page) { show(it,tab=true) }
        view.build()
        view.attach()
        if(spec.strip) strip(view)
        setContentView(surface)
        view.render(state); view.diagnosticsChanged()
    }
    private fun headerTitle(view:CrownPage):String {
        val spec=view.page.spec
        val title=view.title ?: spec.title?.text(TitleLanguage.japanese(this)).orEmpty()
        return if(spec.upperCaseTitle) title.uppercase(java.util.Locale.ROOT) else title
    }
    private fun header(view:CrownPage,spec:PageSpec) {
        surface.button(fonts,"",24,9,80,72,R.drawable.climate_back,flat=true,description="Back",textSize=null) { navigateBack() }
        titleLabel=surface.label(fonts,headerTitle(view),120,9,spec.titleWidth,72,spec.titleSize,gradient=true).apply {
            setOnLongClickListener { show(Page.DIAGNOSTICS); true }
        }
        view.header()
        if(spec.phoneButton) surface.button(fonts,"",1176,9,80,72,R.drawable.climate_smartphone,flat=true,description="Choose phone connection",textSize=null) { show(Page.PHONE_LINK) }
    }
    private fun strip(view:CrownPage) {
        val strip=ClimateStripView(this,{ source.act(it) },{ show(Page.HOME) }) { expanded ->
            surface.moveClimateStrip(if(expanded) 544 else 632,if(expanded) 176 else 88)
        }
        surface.place(strip,0,632,1280,88)
        view.renderers.add { strip.update(it,source.writable,source.airflowWritable) }
    }
}
