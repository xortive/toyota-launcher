package dev.crown.headunit.projection

/** Credentials stay in memory; never include this object in diagnostics. */
class AutoWifiNetwork(val ssid:String,val password:String,val ip:String,val bssid:String,val band:Int,val channel:Int,val prefixLength:Int=24) {
    init {
        require(prefixLength in 1..32)
        require(ssid.isNotBlank() && password.length>=8)
        require(bssid.matches(Regex("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}")) && bssid!="02:00:00:00:00:00")
        require(ip.split('.').let { it.size==4 && it.all { n -> n.toIntOrNull() in 0..255 } } && !ip.startsWith("127."))
    }
    fun accepts(peer:String):Boolean {
        fun number(value:String):Long? {
            val parts=value.split('.').map { it.toIntOrNull() ?: return null }
            if(parts.size!=4 || parts.any { it !in 0..255 })return null
            return parts.fold(0L) { a,n -> (a shl 8) or n.toLong() }
        }
        val host=number(ip) ?: return false; val remote=number(peer) ?: return false
        val mask=(0xffffffffL shl (32-prefixLength)) and 0xffffffffL
        return remote!=host && (remote and mask)==(host and mask)
    }
    override fun toString()="Android Auto Wi-Fi network"
}
