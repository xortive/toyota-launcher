package dev.crown.headunit.projection

/** OEM c.i checks this opaque result only before an eligible idle wired start. */
data class NativeStartPreflight(val receiverEnabled:Boolean,val status:Int) {
    val allowed:Boolean get()=receiverEnabled && status==129
    companion object {
        /** Values below 128 are normalized by the factory; 129 is not an activation diagnosis. */
        fun evaluate(receiverEnabled:Boolean,reply:Int)=NativeStartPreflight(receiverEnabled,if(reply<128)129 else reply)
    }
}
