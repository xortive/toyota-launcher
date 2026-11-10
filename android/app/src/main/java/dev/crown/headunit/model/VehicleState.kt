package dev.crown.headunit.model

import java.util.Locale

enum class Airflow { FACE, FACE_FEET, FEET, FEET_WINDSHIELD }
enum class TemperatureUnit { CELSIUS, FAHRENHEIT }
sealed class Temperature {
    data class Numeric(val tenths: Int, val unit: TemperatureUnit = TemperatureUnit.CELSIUS) : Temperature()
    data object Low : Temperature()
    data object High : Temperature()
    data object Unknown : Temperature()
    fun label(): String = when (this) {
        is Numeric -> String.format(Locale.US, "%.1f", tenths / 10.0)
        Low -> "LO"
        High -> "HI"
        Unknown -> "—"
    }
}

enum class AmpSetting(val minimum: Int, val maximum: Int, val neutral: Int) {
    VOLUME(0, 127, 40), FADE(0, 14, 7), BALANCE(0, 14, 7),
    BASS(2, 12, 7), TREBLE(2, 12, 7), MID(2, 12, 7)
}
data class AmpValue(val current: Int? = null, val lastValid: Int? = null) {
    fun feedback(value: Int, setting: AmpSetting): AmpValue =
        if (value in setting.minimum..setting.maximum) AmpValue(value, value) else copy(current = null)
    fun adjusted(delta: Int, setting: AmpSetting): Int? =
        current?.let {
            // User's quiet-side stop: higher stored bytes are valid feedback, but − must not pass 40.
            if(setting==AmpSetting.VOLUME && delta<0 && it>=40) it
            else (it + if (setting == AmpSetting.VOLUME) -delta else delta).coerceIn(setting.minimum, setting.maximum)
        }
}
data class VehicleState(
    val passenger: Temperature = Temperature.Unknown,
    val driver: Temperature = Temperature.Unknown,
    val outsideCelsius: Double? = null,
    val power: Boolean? = null, val ac: Boolean? = null, val dual: Boolean? = null,
    val auto: Boolean? = null, val recirculation: Boolean? = null,
    val frontDefrost: Boolean? = null, val rearDefogger: Boolean? = null,
    val windshield: Boolean? = null, val face: Boolean? = null, val feet: Boolean? = null,
    val fan: Int? = null, val profileId: Int? = null,
    val amplifier: Map<AmpSetting, AmpValue> = AmpSetting.entries.associateWith { AmpValue() },
    val asl: Boolean? = null,
    val requestedAirflow:Airflow?=null
) {
    val airflowChanging get()=requestedAirflow!=null && requestedAirflow!=airflow
    fun withAirflowRequest(requested:Airflow?)=copy(requestedAirflow=requested)
    val airflow: Airflow? get() = when (Triple(windshield, face, feet)) {
        Triple(false, true, false) -> Airflow.FACE
        Triple(false, true, true) -> Airflow.FACE_FEET
        Triple(false, false, true) -> Airflow.FEET
        Triple(true, false, true) -> Airflow.FEET_WINDSHIELD
        else -> null
    }
    companion object {
        fun demo() = VehicleState(
            passenger = Temperature.Numeric(220), driver = Temperature.Numeric(220), outsideCelsius = 17.0,
            power = true, ac = true, dual = true, auto = false, recirculation = false,
            frontDefrost = false, rearDefogger = false, windshield = false, face = true, feet = false, fan = 1,
            amplifier = AmpSetting.entries.associateWith { AmpValue(it.neutral, it.neutral) }, asl = false
        )
    }
}
sealed class VehicleAction {
    data class TemperatureStep(val passenger: Boolean, val delta: Int) : VehicleAction()
    data class FanStep(val delta: Int) : VehicleAction()
    data class SelectFan(val level: Int) : VehicleAction()
    data class SetAmplifier(val setting: AmpSetting, val value: Int) : VehicleAction()
    data class SelectAirflow(val mode: Airflow) : VehicleAction()
    data class Toggle(val control: ToggleControl) : VehicleAction()
    data class AmplifierStep(val setting: AmpSetting, val delta: Int) : VehicleAction()
    data class Asl(val enabled: Boolean) : VehicleAction()
}
enum class ToggleControl { POWER, AC, DUAL, AUTO, RECIRCULATION, FRONT, REAR }

// Offline simulation only. Live feedback never runs through this reducer.
fun VehicleState.simulate(action: VehicleAction): VehicleState = when (action) {
    is VehicleAction.TemperatureStep -> {
        val current = if (action.passenger) passenger else driver
        val next = when (current) {
            Temperature.Low -> if (action.delta > 0) Temperature.Numeric(180) else current
            Temperature.High -> if (action.delta < 0) Temperature.Numeric(325) else current
            is Temperature.Numeric -> when {
                current.tenths + action.delta * 5 < 180 -> Temperature.Low
                current.tenths + action.delta * 5 > 325 -> Temperature.High
                else -> Temperature.Numeric(current.tenths + action.delta * 5)
            }
            Temperature.Unknown -> current
        }
        if (action.passenger) copy(passenger = next)
        else if (dual == false) copy(driver = next, passenger = next)
        else copy(driver = next)
    }
    is VehicleAction.SelectFan -> { require(action.level in 1..7); copy(fan = action.level) }
    is VehicleAction.SetAmplifier -> { require(action.value in action.setting.minimum..action.setting.maximum); copy(amplifier = amplifier + (action.setting to AmpValue(action.value, action.value))) }
    is VehicleAction.FanStep -> copy(fan = fan?.let { (it + action.delta).coerceIn(0, 7) })
    is VehicleAction.SelectAirflow -> copy(
        windshield = action.mode == Airflow.FEET_WINDSHIELD,
        face = action.mode == Airflow.FACE || action.mode == Airflow.FACE_FEET,
        feet = action.mode != Airflow.FACE
    )
    is VehicleAction.Toggle -> when (action.control) {
        ToggleControl.POWER -> copy(power = !(power ?: false))
        ToggleControl.AC -> copy(ac = !(ac ?: false))
        ToggleControl.DUAL -> if (dual == true) copy(dual = false, passenger = driver) else copy(dual = true)
        ToggleControl.AUTO -> copy(auto = !(auto ?: false))
        ToggleControl.RECIRCULATION -> copy(recirculation = !(recirculation ?: false))
        ToggleControl.FRONT -> copy(frontDefrost = !(frontDefrost ?: false))
        ToggleControl.REAR -> copy(rearDefogger = !(rearDefogger ?: false))
    }
    is VehicleAction.AmplifierStep -> {
        val value = amplifier.getValue(action.setting)
        val next = value.adjusted(action.delta, action.setting)
        if (next == null) this else copy(amplifier = amplifier + (action.setting to AmpValue(next, next)))
    }
    is VehicleAction.Asl -> copy(asl = action.enabled)
}
