package dev.crown.headunit.projection

/** Advisory phone messages recovered from the factory UI. These do not establish
 * connection ownership, count as protocol progress, or request native teardown. */
data class ProjectionPhoneFeedback(val kind:Kind,val message:String,val requiresPhoneAction:Boolean) {
    enum class Kind { COMMUNICATION_INTERRUPTED, UNSUPPORTED_IOS, CHECK_BLUETOOTH_SETTINGS }
    companion object {
        fun fromCapability(state:Int):ProjectionPhoneFeedback?=when(state) {
            -2 -> ProjectionPhoneFeedback(Kind.COMMUNICATION_INTERRUPTED,
                "CarPlay communication interrupted. Reconnecting.",false)
            -1 -> ProjectionPhoneFeedback(Kind.UNSUPPORTED_IOS,
                "CarPlay reports that this iPhone’s iOS version is unsupported. Check for an iOS update.",true)
            0 -> ProjectionPhoneFeedback(Kind.CHECK_BLUETOOTH_SETTINGS,
                "Check the Bluetooth settings on your iPhone to allow CarPlay.",true)
            else -> null
        }
    }
}
