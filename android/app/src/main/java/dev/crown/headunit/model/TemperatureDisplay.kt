package dev.crown.headunit.model

import android.content.Context
import java.util.Locale
import kotlin.math.roundToInt

/** Display preference only: vehicle commands and feedback retain their original scale. */
object TemperatureDisplay {
    fun unit(context:Context)=if(context.getSharedPreferences("appearance",Context.MODE_PRIVATE)
        .getBoolean("fahrenheit",false)) TemperatureUnit.FAHRENHEIT else TemperatureUnit.CELSIUS
    fun setUnit(context:Context,unit:TemperatureUnit) {
        context.getSharedPreferences("appearance",Context.MODE_PRIVATE).edit()
            .putBoolean("fahrenheit",unit==TemperatureUnit.FAHRENHEIT).apply()
    }
    fun label(context:Context,value:Temperature)=label(value,unit(context))
    fun label(value:Temperature,unit:TemperatureUnit):String {
        if(value !is Temperature.Numeric) return value.label()
        val celsius=if(value.unit==TemperatureUnit.CELSIUS) value.tenths/10.0 else (value.tenths/10.0-32)*5/9
        // Crown discrete setpoint scale: LO at the 65 endpoint, then 66–95.
        // One displayed degree always corresponds to one half-degree Celsius step.
        return if(unit==TemperatureUnit.FAHRENHEIT) (66+((celsius-18)*2).roundToInt()).toString()
            else String.format(Locale.US,"%.1f",celsius)
    }
    fun ambient(value:Double?,unit:TemperatureUnit):String = value?.let {
        if(unit==TemperatureUnit.FAHRENHEIT) (it*9/5+32).roundToInt().toString()
        else String.format(Locale.US,"%.1f",it)
    } ?: "—"
}
