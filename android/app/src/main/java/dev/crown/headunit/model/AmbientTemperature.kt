package dev.crown.headunit.model

import kotlin.math.round

/** FYT module 0 field 40: biased tenths, bit 28 indicates Fahrenheit. Zero is unavailable. */
object AmbientTemperature {
    fun celsius(packed: Int?): Double? {
        if (packed == null || packed == 0 || packed and 0x1000ffff != packed) return null
        val payload = packed and 0xffff
        if (payload !in 1..3000) return null
        val degrees = (payload - 1000) / 10.0
        val celsius = if (packed and 0x10000000 != 0) (degrees - 32) * 5 / 9 else degrees
        return round(celsius * 10) / 10
    }
}
