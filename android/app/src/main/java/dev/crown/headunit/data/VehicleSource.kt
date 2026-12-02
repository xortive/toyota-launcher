package dev.crown.headunit.data

import dev.crown.headunit.model.*

/** What a screen shows and controls: [start] begins observing, [stop] ends it. */
interface VehicleSource {
    val writable: Boolean
    val airflowWritable: Boolean get() = writable
    /** Connection or command status for Diagnostics. */
    val status: String
    /** Newest-first raw vehicle callbacks for Diagnostics. */
    val rawLog: List<String> get() = emptyList()
    fun start()
    fun stop()
    fun act(action: VehicleAction)
}
class MockVehicleSource(private val changed: (VehicleState) -> Unit) : VehicleSource {
    private var state = VehicleState.demo()
    override val writable = true
    override val status = "Demo · no vehicle connection"
    override fun start() { changed(state) }
    override fun stop() {}
    override fun act(action: VehicleAction) { state = state.simulate(action); changed(state) }
}
