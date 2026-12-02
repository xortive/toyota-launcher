package dev.crown.headunit.data

import android.content.Context
import dev.crown.headunit.model.TemperatureUnit

/** Diagnostics overrides for decoding FYT climate callbacks: the temperature unit the CAN box reports in
 *  and whether callbacks 27/28 are swapped between driver and passenger. Every FytVehicleSource follows these. */
object FytCallbackSettings {
    private val listeners = mutableSetOf<() -> Unit>()
    private fun prefs(context: Context) = context.getSharedPreferences("fyt-callback", Context.MODE_PRIVATE)
    fun unit(context: Context): TemperatureUnit =
        if (prefs(context).getBoolean("fahrenheit", false)) TemperatureUnit.FAHRENHEIT else TemperatureUnit.CELSIUS
    fun reverseSides(context: Context) = prefs(context).getBoolean("reverse-sides", false)
    fun setUnit(context: Context, unit: TemperatureUnit) {
        prefs(context).edit().putBoolean("fahrenheit", unit == TemperatureUnit.FAHRENHEIT).apply(); notifyChanged()
    }
    fun setReverseSides(context: Context, reverse: Boolean) {
        prefs(context).edit().putBoolean("reverse-sides", reverse).apply(); notifyChanged()
    }
    /** Main thread only. */
    fun observe(listener: () -> Unit) { listeners.add(listener) }
    fun unobserve(listener: () -> Unit) { listeners.remove(listener) }
    private fun notifyChanged() { listeners.toList().forEach { it() } }
}
