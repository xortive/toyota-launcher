package dev.crown.headunit.projection

import android.net.wifi.WifiConfiguration
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

object AutoWifiNetworkLocator {
    fun find(config:WifiConfiguration,allowedInterfaces:Set<String>?=null):AutoWifiNetwork? {
        val interfaces=NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        for(network in interfaces.filter { (allowedInterfaces==null || it.name in allowedInterfaces) && (it.name.contains("wlan") || it.name.startsWith("ap")) }.sortedBy { if(it.name.startsWith("ap") || it.name.endsWith("1"))0 else 1 }) {
            val address=network.interfaceAddresses.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress } ?: continue
            val mac=network.hardwareAddress?.takeIf { it.size==6 }?.joinToString(":") { "%02x".format(it.toInt() and 255) }
                ?: runCatching { File("/sys/class/net/${network.name}/address").readText().trim() }.getOrNull() ?: continue
            val band=runCatching { config.javaClass.getField("apBand").getInt(config) }.getOrDefault(0)
            val channel=runCatching { config.javaClass.getField("apChannel").getInt(config) }.getOrDefault(0)
            val result=runCatching { AutoWifiNetwork(config.SSID,config.preSharedKey,address.address.hostAddress!!,mac,band,channel,address.networkPrefixLength.toInt()) }.getOrNull()
            if(result!=null)return result
        }
        return null
    }
}
