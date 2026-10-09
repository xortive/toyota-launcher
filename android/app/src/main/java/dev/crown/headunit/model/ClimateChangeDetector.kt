package dev.crown.headunit.model

/** Initial/reconnect snapshots and amplifier updates must never summon a climate popup. */
class ClimateChangeDetector {
    private var previous: VehicleState? = null
    fun reset() { previous = null }
    fun baseline(state: VehicleState) { previous = state }
    fun changed(state: VehicleState): Boolean {
        val old = previous
        previous = state
        if (old == null || old.profileId != state.profileId) return false
        fun <T> differs(a: T?, b: T?) = a != null && b != null && a != b
        fun temperature(a: Temperature, b: Temperature) = a != Temperature.Unknown && b != Temperature.Unknown && a != b
        return temperature(old.passenger,state.passenger) || temperature(old.driver,state.driver) ||
            differs(old.power,state.power) || differs(old.ac,state.ac) || differs(old.dual,state.dual) ||
            differs(old.auto,state.auto) || differs(old.recirculation,state.recirculation) ||
            differs(old.frontDefrost,state.frontDefrost) || differs(old.rearDefogger,state.rearDefogger) ||
            differs(old.windshield,state.windshield) || differs(old.face,state.face) ||
            differs(old.feet,state.feet) || differs(old.fan,state.fan)
    }
}
