package dev.crown.headunit.ui

import android.content.Intent
import android.provider.Settings
import dev.crown.headunit.navigation.Page

/** Settings menu: audio, display, connectivity, launcher settings and the Android settings app. */
class SettingsPage(host:PageHost):CrownPage(host,Page.SETTINGS) {
    override fun build() {
        button("Audio",100,150,500,110) { host.navigate(Page.EQUALIZER) }
        button("Display",680,150,500,110) { host.navigate(Page.DISPLAY_SETTINGS) }
        button("Connectivity",100,305,500,110) { host.navigate(Page.CONNECTIVITY) }
        button("Launcher settings",680,305,500,110) { host.navigate(Page.LAUNCHER_SETTINGS) }
        button("Android settings",100,460,1080,110) { runCatching { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) }.onFailure { toast("Settings app unavailable") } }
    }
}
