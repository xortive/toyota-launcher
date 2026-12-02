package dev.crown.headunit.ui

import android.content.Context
import dev.crown.headunit.EmulatorPreview
import dev.crown.headunit.media.EmulatorMedia
import dev.crown.headunit.media.MediaRepository
import dev.crown.headunit.projection.ProjectionSettings
import dev.crown.headunit.projection.WifiRegion
import dev.crown.headunit.projection.WifiRegions

/** Action screens opened from Launcher settings. */
sealed class LauncherTask(override val action:String):Task {
    /** Emulator media scenario; options follow [EmulatorMedia.Scenario]. */
    data object PreviewScenario:LauncherTask("preview-scenario") {
        fun scenario(index:Int)=EmulatorMedia.Scenario.entries.getOrNull(index)
    }
    /** Wi-Fi country for the projection hotspot; options follow [WifiRegions.all]. */
    data object WifiCountry:LauncherTask("wifi-region") {
        val options get()=WifiRegions.all.map { it.name }
        fun region(index:Int):WifiRegion?=WifiRegions.all.getOrNull(index)
    }
    companion object {
        fun decode(action:String):LauncherTask?=when(action) {
            PreviewScenario.action->PreviewScenario
            WifiCountry.action->WifiCountry
            else->null
        }
    }
}

class LauncherTasks(private val context:Context):TaskHandler {
    override fun submit(screen:ActionScreen,index:Int,value:String):TaskResult? {
        when(LauncherTask.decode(screen.action) ?: return null) {
            LauncherTask.PreviewScenario->if(EmulatorPreview.enabled) LauncherTask.PreviewScenario.scenario(index)?.let { MediaRepository.get(context).previewScenario(it) }
            LauncherTask.WifiCountry->ProjectionSettings.setWifiRegion(context,LauncherTask.WifiCountry.region(index) ?: return TaskResult.Error("Select a region"))
        }
        return TaskResult.Done()
    }
}
