package dev.crown.headunit.projection

object HotspotPolicy {
    data class Radio(val band:Int,val channel:Int)
    /** WifiConfiguration.AP_BAND_5GHZ; also the band value native command 225 and Android Auto discovery expect. */
    const val BAND_5GHZ=1
    /** Projection always uses 5 GHz; a preferred channel legal in the region is kept, otherwise the region's first channel. */
    fun radio(region:WifiRegion,preferredChannel:Int)=Radio(BAND_5GHZ,preferredChannel.takeIf { it in region.channels } ?: region.channels.first())
    fun validCredentials(ssid:String?,password:String?)=ssid!=null && ssid.toByteArray(Charsets.UTF_8).size in 1..32 && password!=null && password.length in 8..63
}
