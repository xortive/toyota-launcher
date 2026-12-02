package dev.crown.headunit.ui

import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.crown.headunit.ClimateOsdService
import dev.crown.headunit.EmulatorPreview
import dev.crown.headunit.headunit.VolumeOverlay
import dev.crown.headunit.media.EmulatorMedia
import dev.crown.headunit.media.MediaRepository
import dev.crown.headunit.model.TemperatureDisplay
import dev.crown.headunit.model.TemperatureUnit
import dev.crown.headunit.navigation.Page
import dev.crown.headunit.projection.HotspotPolicy
import dev.crown.headunit.projection.ProjectionSettings
import dev.crown.headunit.projection.WifiRegions

/** Launcher preferences: heading language, units, CarPlay frame rate, Wi-Fi region, popups and the Home app. */
class LauncherSettingsPage(host:PageHost):CrownPage(host,Page.LAUNCHER_SETTINGS) {
    override fun build() {
        val list=settingsList(66,116,1148,568)
        if(EmulatorPreview.enabled) list.navigation("Preview scenario",MediaRepository.get(activity).previewScenario?.title ?: "Bluetooth music") {
            val options=EmulatorMedia.Scenario.entries
            host.open(LauncherTask.PreviewScenario.screen("Preview scenario",options=options.map { it.title },selected=options.indexOf(MediaRepository.get(activity).previewScenario)))
        }
        val overlayAllowed=Settings.canDrawOverlays(activity)
        list.navigation("Display over other apps",if(overlayAllowed) "Enabled in Android settings" else "Enable this permission in Android settings first") {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:${activity.packageName}")))
        }
        list.choice("Title language","Page headings and outside temperature",listOf("English","日本語"),{ if(japaneseTitles) 1 else 0 }) { index ->
            TitleLanguage.setJapanese(activity,index==1); host.updateTitle()
        }
        val units=listOf(TemperatureUnit.CELSIUS,TemperatureUnit.FAHRENHEIT)
        list.choice("Temperature units","Climate controls and outside temperature",listOf("°C","°F"),{ units.indexOf(TemperatureDisplay.unit(activity)) }) { index ->
            TemperatureDisplay.setUnit(activity,units[index])
        }
        val rates=ProjectionSettings.FRAME_RATES
        list.choice("CarPlay frame rate","Applies from the next phone connection",rates.map { "$it fps" },{ rates.indexOf(ProjectionSettings.frameRate(activity)) }) { index ->
            ProjectionSettings.setFrameRate(activity,rates[index])
        }
        val region=ProjectionSettings.wifiRegion(activity)
        list.navigation("Wi-Fi region","${region.name} · channel ${HotspotPolicy.radio(region,ProjectionSettings.factoryChannel()).channel}") {
            host.open(LauncherTask.WifiCountry.screen("Wi-Fi region","Wi-Fi country for this head unit. Phone projection uses its 5 GHz channels.",
                options=LauncherTask.WifiCountry.options,selected=WifiRegions.all.indexOf(region)))
        }
        if(overlayAllowed) {
            list.toggle("Volume popup","Show volume controls over apps and phone projection",{ VolumeOverlay.enabled(activity) }) { VolumeOverlay.setEnabled(activity,!VolumeOverlay.enabled(activity)) }
            list.toggle("Climate popup","Show climate controls over other apps",{ ClimateOsdService.enabled(activity) }) { ClimateOsdService.setEnabled(activity,!ClimateOsdService.enabled(activity)) }
            list.toggle("Bluetooth call popup","Bluetooth calls only; phone projection handles its own calls",
                { ClimateOsdService.phoneEnabled(activity) }) { ClimateOsdService.setPhoneEnabled(activity,!ClimateOsdService.phoneEnabled(activity)) }
        }
        val selected=activity.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName==activity.packageName
        if(selected) list.info("Default launcher","Toyota Launcher is your Home app")
        else list.navigation("Default launcher","Choose your Home app") { chooseHome() }
        list.navigation("Diagnostics","Device information and log snapshots") { host.navigate(Page.DIAGNOSTICS) }
    }
    private fun chooseHome() {
        if(Build.VERSION.SDK_INT>=29) {
            val roles=activity.getSystemService(RoleManager::class.java)
            if(roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                if(roles.isRoleHeld(RoleManager.ROLE_HOME)) { toast("Toyota Launcher is already your Home app"); return }
                if(runCatching { activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME),17) }.isSuccess) return
            }
        }
        runCatching { activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { toast("Choose Toyota Launcher as the default Home app in Android settings") }
    }
}
