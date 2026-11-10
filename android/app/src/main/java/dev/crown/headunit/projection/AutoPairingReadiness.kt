package dev.crown.headunit.projection

import dev.crown.headunit.media.BluetoothState

/** A remembered or paired address cannot establish an idle live HFP link. */
object AutoPairingReadiness {
    fun ready(state:BluetoothState,address:String?):Boolean {
        var requested=address?.uppercase(java.util.Locale.ROOT) ?: return false
        if(requested.matches(Regex("[0-9A-F]{12}")))requested=requested.chunked(2).joinToString(":")
        if(!requested.matches(Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}")))return false
        return state.linked && state.powerOn!=false && state.phone.phase==2 && state.address?.equals(requested,ignoreCase=true)==true && !state.phone.uncertainCall
    }
    const val SETUP="Pair and connect this Android phone in Select phone for Bluetooth calls. Approve pairing on your phone."
}
