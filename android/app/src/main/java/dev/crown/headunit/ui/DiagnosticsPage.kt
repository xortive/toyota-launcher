package dev.crown.headunit.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.crown.headunit.ClimateOsdService
import dev.crown.headunit.EmulatorPreview
import dev.crown.headunit.headunit.HeadunitRepository
import dev.crown.headunit.data.FytCallbackSettings
import dev.crown.headunit.model.TemperatureUnit
import dev.crown.headunit.navigation.Page
import dev.crown.headunit.projection.ProjectionDiagnostics
import dev.crown.headunit.projection.ProjectionService
import java.util.ArrayDeque

/** Device and vehicle-connection details, FYT callback options, log snapshots and the report copy. */
class DiagnosticsPage(host:PageHost):CrownPage(host,Page.DIAGNOSTICS) {
    private var statusLabel:CrownLabel?=null
    private var callbackLabel:CrownLabel?=null
    override fun build() {
        // The demo vehicle exists for emulator previews; on the car the climate strip always drives the real vehicle.
        val slots=ArrayDeque(listOf(66,346,626,906))
        if(EmulatorPreview.enabled) button(if(host.liveVehicle) "USE DEMO" else "CONNECT FYT",slots.removeFirst(),120,260,76) { host.useLiveVehicle(!host.liveVehicle) }
        button("COPY REPORT",slots.removeFirst(),120,260,76) { copyReport() }
        fun callbackUnit()=if(FytCallbackSettings.unit(activity)==TemperatureUnit.CELSIUS) "CALLBACK °C" else "CALLBACK °F"
        val callback=button(callbackUnit(),slots.removeFirst(),120,260,76) {
            FytCallbackSettings.setUnit(activity,if(FytCallbackSettings.unit(activity)==TemperatureUnit.CELSIUS) TemperatureUnit.FAHRENHEIT else TemperatureUnit.CELSIUS)
            refresh()
        }
        updates.add { callback.displayLabel=callbackUnit(); callback.contentDescription=callback.displayLabel }
        val swap=button("SWAP SIDES",slots.removeFirst(),120,260,76,indicator=true) {
            FytCallbackSettings.setReverseSides(activity,!FytCallbackSettings.reverseSides(activity)); refresh()
        }
        updates.add { swap.selectedState=FytCallbackSettings.reverseSides(activity) }
        val metrics=activity.resources.displayMetrics
        label("${Build.MANUFACTURER} ${Build.MODEL} · API ${Build.VERSION.SDK_INT} · ${metrics.widthPixels}×${metrics.heightPixels}",66,220,1148,40,24f)
        listOf("com.syu.ms","com.syu.canbus","com.syu.carlink").forEachIndexed { i,pkg -> label(packageInfo(pkg),66,272+i*40,1148,36,20f) }
        callbackLabel=label("",66,402,1148,42,22f)
        label("IS300 event controls use vehicle feedback; no settings are sent on reconnect.",66,453,1148,36,22f)
        label("Phone receiver: ${if(ProjectionService.stockDisabled(activity)) "stock Car Link disabled" else "one-time ADB setup needed"}",66,493,1148,36,22f)
        lateinit var saveLogs:CrownButton
        saveLogs=button("Save log snapshot",66,533,1060,52) {
            saveLogs.isEnabled=false
            ProjectionDiagnostics.saveSnapshot(activity) { result ->
                if(!activity.isDestroyed) {
                    saveLogs.isEnabled=true
                    toast(if(result.isSuccess) "Log snapshot saved" else "Could not save log snapshot")
                }
            }
        }
        val climatePopup=button("Climate popup",66,599,500,64,indicator=true) {
            if(!Settings.canDrawOverlays(activity)) requestOverlay()
            else { ClimateOsdService.setEnabled(activity,!ClimateOsdService.enabled(activity)); refresh() }
        }
        val callPopup=button("Bluetooth call popup",626,599,500,64,indicator=true) {
            if(!Settings.canDrawOverlays(activity)) requestOverlay()
            else { ClimateOsdService.setPhoneEnabled(activity,!ClimateOsdService.phoneEnabled(activity)); refresh() }
        }
        updates.add { climatePopup.selectedState=ClimateOsdService.enabled(activity); callPopup.selectedState=ClimateOsdService.phoneEnabled(activity) }
        statusLabel=label(host.vehicle.status,66,668,1148,30,18f)
        refresh()
    }
    override fun diagnosticsChanged() {
        statusLabel?.value=host.vehicle.status
        callbackLabel?.value="Profile ${host.vehicleState.profileId ?: "—"} · ${host.vehicle.rawLog.firstOrNull() ?: "No vehicle callback received"}"
    }
    private fun requestOverlay() { activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:${activity.packageName}"))) }
    @Suppress("DEPRECATION")
    private fun packageInfo(name:String):String=try {
        val info=activity.packageManager.getPackageInfo(name,0)
        val code=if(Build.VERSION.SDK_INT>=28) info.longVersionCode else info.versionCode.toLong()
        "$name · ${info.versionName} ($code)"
    } catch (_:Exception) { "$name · not installed / not visible" }
    private fun copyReport() {
        val vehicle=host.vehicle; val state=host.vehicleState
        val report=buildString {
            appendLine("Crown ${runCatching { activity.packageManager.getPackageInfo(activity.packageName,0).versionName }.getOrNull() ?: "unknown"} · ${vehicle.status}")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL} · API ${Build.VERSION.SDK_INT} · build ${Build.DISPLAY}")
            appendLine("Panel ${activity.resources.displayMetrics.widthPixels}x${activity.resources.displayMetrics.heightPixels}")
            for(p in listOf("com.syu.ms","com.syu.canbus","com.syu.carlink","com.syu.settings")) appendLine(packageInfo(p))
            appendLine("Profile ${state.profileId}; callback unit ${FytCallbackSettings.unit(activity)}; swap ${FytCallbackSettings.reverseSides(activity)}")
            appendLine("State: $state")
            val sound=HeadunitRepository.get(activity).sound
            appendLine("Headunit sound: $sound")
            appendLine("Navigation prompt level (module 4 callback 16): ${sound.values[16]}; audible effect unverified in installed firmware, hidden from everyday settings.")
            appendLine("Phone projection shares FYT player trim 6. Native navigation uses trim 7; projection prompt mixing remains unverified.")
            appendLine("Raw callbacks (newest first):")
            vehicle.rawLog.forEach { appendLine(it) }
            appendLine("Writes only follow explicit UI actions. No profile change or startup writes.")
        }
        (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Crown diagnostics",report))
        toast("Report copied")
    }
}
