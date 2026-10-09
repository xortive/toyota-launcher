package dev.crown.headunit.data

import dev.crown.headunit.model.*

interface VehicleSource {
    val writable: Boolean
    fun start()
    fun stop()
    fun act(action: VehicleAction)
}
class MockVehicleSource(private val changed: (VehicleState) -> Unit) : VehicleSource {
    private var state = VehicleState.demo()
    override val writable = true
    override fun start() { changed(state) }
    override fun stop() {}
    override fun act(action: VehicleAction) { state = state.simulate(action); changed(state) }
}
