package dev.crown.headunit.projection

/** What an idle native receiver needs before a new connection attempt. */
sealed interface ReceiverPreparation {
    /** Run the full idle configuration (201/220/218/213/214/219/223); command 218 is rejected once initialized. */
    data class Reconfigure(val driverSide:Int,val frameRate:Int):ReceiverPreparation
    /** Only the driver side changed; command 214 applies it without reinitializing. */
    data class DriverSide(val side:Int):ReceiverPreparation
    data object None:ReceiverPreparation
    companion object {
        /** [state] is the native session state; 0 is idle. An unknown driver side defers any reconfiguration. */
        fun plan(state:Int,driverSide:Int?,configuredSide:Int?,frameRate:Int,configuredFrameRate:Int?):ReceiverPreparation=when {
            state!=0 || driverSide==null -> None
            frameRate!=configuredFrameRate -> Reconfigure(driverSide,frameRate)
            driverSide!=configuredSide -> DriverSide(driverSide)
            else -> None
        }
    }
}
