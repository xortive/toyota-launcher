package dev.crown.headunit.projection

/** Installed CC3L receiver contract. Commands do not use FYT Toolkit module framing. */
object ProjectionProtocol {
    const val SERVICE = "CarplayServer"
    const val DESCRIPTOR = "CarplayServer.ICarplayService"
    const val LISTENER_DESCRIPTOR = "CarplayServer.ICarplayListener"
    const val STATE = 215
    fun transaction(command: Int): Int {
        require(command in 0..65535)
        return (command shl 8) or 2
    }
}
