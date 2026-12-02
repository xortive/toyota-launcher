package dev.crown.headunit.projection

import android.content.Context

/** A Wi-Fi regulatory region and its 5 GHz channels that need no radar detection (DFS). */
data class WifiRegion(val code:String,val name:String,val channels:List<Int>)

object WifiRegions {
    private val UNII1=listOf(36,40,44,48)
    private val UNII1_UNII3=UNII1+listOf(149,153,157,161,165)
    val all=listOf(
        WifiRegion("US","United States",UNII1_UNII3),
        WifiRegion("CA","Canada",UNII1_UNII3),
        WifiRegion("MX","Mexico",UNII1_UNII3),
        WifiRegion("GB","United Kingdom",UNII1),
        WifiRegion("IE","Ireland",UNII1),
        WifiRegion("DE","Germany",UNII1),
        WifiRegion("FR","France",UNII1),
        WifiRegion("IT","Italy",UNII1),
        WifiRegion("ES","Spain",UNII1),
        WifiRegion("NL","Netherlands",UNII1),
        WifiRegion("SE","Sweden",UNII1),
        WifiRegion("CH","Switzerland",UNII1),
        WifiRegion("JP","Japan",UNII1),
        WifiRegion("KR","South Korea",UNII1+listOf(149,153,157,161)),
        WifiRegion("CN","China",UNII1_UNII3),
        WifiRegion("HK","Hong Kong",UNII1_UNII3),
        WifiRegion("SG","Singapore",UNII1_UNII3),
        WifiRegion("AU","Australia",UNII1_UNII3),
        WifiRegion("NZ","New Zealand",UNII1_UNII3),
    )
    val default=all.first()
    fun find(code:String?)=all.firstOrNull { it.code==code } ?: default
    /** Region for the country Android reports. Unlisted countries get 36–48, which need no radar detection almost everywhere. */
    fun forCountry(code:String?)=all.firstOrNull { it.code.equals(code,ignoreCase=true) } ?: WifiRegion(code.orEmpty().uppercase(),code.orEmpty(),UNII1)
}

/** User choices for the head unit's Wi-Fi and phone projection, stored in app preferences. */
object ProjectionSettings {
    val FRAME_RATES=listOf(30,60)
    private const val DEFAULT_FRAME_RATE=60
    private fun prefs(context:Context)=context.getSharedPreferences("projection-settings",Context.MODE_PRIVATE)
    fun wifiRegion(context:Context)=WifiRegions.find(prefs(context).getString("wifi-region",null))
    fun setWifiRegion(context:Context,region:WifiRegion) {
        prefs(context).edit().putString("wifi-region",region.code).apply()
        applyWifiCountry(context)
    }
    /**
     * Sets the chosen region as the Wi-Fi country for all Wi-Fi on the head unit. Android 10 keeps it in memory only,
     * so Crown applies it when its projection service starts (at boot) and whenever the setting changes.
     */
    fun applyWifiCountry(context:Context):String?=runCatching {
        val wifi=context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        val code=wifiRegion(context).code
        wifi.javaClass.getMethod("setCountryCode",String::class.java).invoke(wifi,code)
        currentWifiCountry(context)
    }.getOrNull()
    /** The country Android currently uses for Wi-Fi, or null when it cannot be read. */
    fun currentWifiCountry(context:Context):String?=runCatching {
        val wifi=context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        wifi.javaClass.getMethod("getCountryCode").invoke(wifi) as String?
    }.getOrNull()
    fun frameRate(context:Context)=prefs(context).getInt("frame-rate",DEFAULT_FRAME_RATE).takeIf { it in FRAME_RATES } ?: DEFAULT_FRAME_RATE
    fun setFrameRate(context:Context,fps:Int) { require(fps in FRAME_RATES); prefs(context).edit().putInt("frame-rate",fps).apply() }
    /** The factory's preferred hotspot channel, or -1 when unset. */
    fun factoryChannel():Int=runCatching {
        Class.forName("android.os.SystemProperties").getMethod("getInt",String::class.java,Int::class.javaPrimitiveType)
            .invoke(null,"syu.wifi.apChannel",-1) as Int
    }.getOrDefault(-1)
}
