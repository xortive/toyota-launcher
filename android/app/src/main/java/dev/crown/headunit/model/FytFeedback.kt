package dev.crown.headunit.model

/** IS300 stock renderer receives half-degree indices, with LO/HI sentinels. */
class FytFeedback(var unit: TemperatureUnit = TemperatureUnit.CELSIUS, var reverseSides: Boolean = false) {
    fun temperature(value: Int): Temperature = when {
        value == -2 -> Temperature.Low
        value == -3 -> Temperature.High
        value in 1..30 -> Temperature.Numeric(
            if (unit == TemperatureUnit.CELSIUS) (value + 35) * 5
            else ((value * 9 + 635) / 10) * 10, unit)
        else -> Temperature.Unknown
    }
    private fun flag(value: Int): Boolean? = when (value) { 0 -> false; 1 -> true; else -> null }
    fun apply(state: VehicleState, code: Int, values: IntArray?): VehicleState {
        val v = values?.firstOrNull() ?: return state
        return when (code) {
            10 -> state.copy(power = flag(v))
            11 -> state.copy(ac = flag(v))
            12 -> state.copy(recirculation = flag(v))
            13 -> state.copy(auto = flag(v))
            14 -> state.copy(dual = flag(v))
            15 -> state.copy(frontDefrost = flag(v))
            16 -> state.copy(rearDefogger = flag(v))
            18 -> state.copy(windshield = flag(v))
            19 -> state.copy(face = flag(v))
            20 -> state.copy(feet = flag(v))
            21 -> state.copy(fan = v.takeIf { it in 0..7 })
            27 -> if (reverseSides) state.copy(passenger = temperature(v)) else state.copy(driver = temperature(v))
            28 -> if (reverseSides) state.copy(driver = temperature(v)) else state.copy(passenger = temperature(v))
            138 -> state.copy(asl = when (v) { 1 -> false; 8 -> true; else -> null })
            1000 -> state.copy(profileId = v.takeIf { it > 0 })
            else -> {
                val setting = when (code) {
                    136 -> AmpSetting.FADE; 137 -> AmpSetting.BALANCE; 139 -> AmpSetting.BASS
                    140 -> AmpSetting.TREBLE; 141 -> AmpSetting.MID; 142 -> AmpSetting.VOLUME
                    else -> null
                } ?: return state
                state.copy(amplifier = state.amplifier + (setting to state.amplifier.getValue(setting).feedback(v, setting)))
            }
        }
    }
    /** Rebuilds both zone temperatures from the latest raw 27/28 callbacks after a unit or side change. */
    fun zones(state: VehicleState, raw: Map<Int, IntArray>): VehicleState =
        intArrayOf(27, 28).fold(state.copy(driver = Temperature.Unknown, passenger = Temperature.Unknown)) { next, code -> apply(next, code, raw[code]) }
    companion object { val codes = intArrayOf(10,11,12,13,14,15,16,18,19,20,21,27,28,136,137,138,139,140,141,142,1000,1001) }
}
