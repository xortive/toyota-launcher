package dev.crown.headunit.projection

/** Uses the installed APK's protobuf definitions; no OEM messages/classes are copied into our APK. */
class OemAutoDiscovery(private val runtime:OemAutoRuntime):AutoDiscoveryMessages {
    private val proto="com.google.android.projection.proto.WifiDiscoveryProtos$"
    private fun build(name:String,configure:(Any)->Unit):ByteArray {
        val builder=runtime.call(runtime.type(proto+name),"newBuilder")!!
        configure(builder)
        return runtime.call(runtime.call(builder,"build")!!,"toByteArray") as ByteArray
    }
    override fun version(band:Int)=build("WifiVersionRequest") {
        runtime.call(it,"setMajorVersion",4); runtime.call(it,"setMinorVersion",3)
        runtime.call(it,"setSupportedWifiChannelType",runtime.enum(proto+"WifiChannelType",if(band==1)"CHANNELS_5GHZ_ONLY" else "CHANNELS_24GHZ_ONLY"))
        runtime.call(it,"addSupportedWifiChannels",0)
    }
    override fun start(network:AutoWifiNetwork)=build("WifiStartRequest") { runtime.call(it,"setIpAddress",network.ip); runtime.call(it,"setPort",3333) }
    override fun startResponse(network:AutoWifiNetwork)=build("WifiStartResponse") {
        runtime.call(it,"setIpAddress",network.ip); runtime.call(it,"setPort",3333)
        runtime.call(it,"setStatus",runtime.enum(proto+"MessageStatus","STATUS_SUCCESS"))
    }
    override fun info(network:AutoWifiNetwork)=build("WifiInfoResponse") {
        runtime.call(it,"setWifiSsid",network.ssid); runtime.call(it,"setWifiPassword",network.password); runtime.call(it,"setWifiBssid",network.bssid)
        runtime.call(it,"setWifiSecurityMode",runtime.enum(proto+"WifiSecurityMode","WPA2_PERSONAL"))
        runtime.call(it,"setAccessPointType",runtime.enum(proto+"AccessPointType","DYNAMIC"))
    }
    override fun versionAccepted(payload:ByteArray):Boolean {
        val message=runtime.call(runtime.type(proto+"WifiVersionResponse"),"parseFrom",payload)!!
        return runtime.call(runtime.call(message,"getVersionStatus")!!,"getNumber")==0 &&
            runtime.call(message,"getMajorVersion")==4 && (runtime.call(message,"getMinorVersion") as Int) in 0..3
    }
    override fun status(name:String,payload:ByteArray,getter:String):Int {
        val message=runtime.call(runtime.type(proto+name),"parseFrom",payload)!!
        return runtime.call(runtime.call(message,getter)!!,"getNumber") as Int
    }
}
