package dev.crown.headunit.media

/** Installed MS u0.f.l selects h (MS native owner) or b (stock frontend notifications). */
enum class NativeRadioOwnerProfile {
    MAIN_SERVER, STOCK_FRONTEND, OTHER_BACKEND, UNKNOWN;
    companion object {
        /** An observed other backend must retain module commands; failed reads do not retire an established native path. */
        fun nativeCommands(type:Int?,wrapperAvailable:Boolean,previous:Boolean)=when(type) {
            0,1,2,3 -> false
            4 -> true
            null -> previous || wrapperAvailable
            else -> previous
        }
        fun configured(type:Int?,msHandler:Boolean?):NativeRadioOwnerProfile=when {
            type==null || type !in 0..4 -> UNKNOWN
            type!=4 -> OTHER_BACKEND
            msHandler==null -> UNKNOWN
            msHandler -> MAIN_SERVER
            else -> STOCK_FRONTEND
        }
    }
}
