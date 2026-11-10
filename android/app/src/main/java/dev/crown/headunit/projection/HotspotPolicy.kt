package dev.crown.headunit.projection

object HotspotPolicy {
    data class Radio(val band:Int,val channel:Int)
    fun radio(preferredChannel:Int,fiveGhz:Boolean):Radio {
        // Prefer 5 GHz for projection when the device and country permit it.
        val band=if(fiveGhz)1 else 0
        val channel=if(band==1) preferredChannel.takeIf { it in listOf(36,40,44,48,149,153,157,161) } ?: 36
            else preferredChannel.takeIf { it in 1..11 } ?: 1
        return Radio(band,channel)
    }
    fun validCredentials(ssid:String?,password:String?)=ssid!=null && ssid.toByteArray(Charsets.UTF_8).size in 1..32 && password!=null && password.length in 8..63
}
