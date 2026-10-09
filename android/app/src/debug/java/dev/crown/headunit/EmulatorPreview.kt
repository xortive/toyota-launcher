package dev.crown.headunit

import android.os.Build

/** Debug emulator builds use the interactive vehicle reducer; real headunits always use FYT. */
object EmulatorPreview {
    val enabled: Boolean = Build.HARDWARE in setOf("ranchu", "goldfish") ||
        Build.FINGERPRINT.startsWith("generic") || Build.PRODUCT.startsWith("sdk_gphone")
}
