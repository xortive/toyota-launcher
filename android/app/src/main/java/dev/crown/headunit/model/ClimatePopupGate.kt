package dev.crown.headunit.model

/**
 * Climate popup readiness. Only the Toolkit link state resets it; command status such as a fan or
 * mode timeout leaves an established baseline in place.
 */
class ClimatePopupGate(private val detector: ClimateChangeDetector = ClimateChangeDetector()) {
    var ready = false
        private set
    /** The initial callback batch has settled; later changes against this baseline may summon the popup. */
    fun settle(state: VehicleState) { detector.baseline(state); ready = true }
    /** Returns true when the link dropped and pending or visible popups must be cleared. */
    fun linked(up: Boolean): Boolean {
        if (up) return false
        ready = false; detector.reset()
        return true
    }
    /** Every state passes through so the baseline tracks it; the result says whether to summon the popup. */
    fun changed(state: VehicleState): Boolean = detector.changed(state) && ready
}
