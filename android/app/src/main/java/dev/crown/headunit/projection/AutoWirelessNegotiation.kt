package dev.crown.headunit.projection

interface AutoDiscoveryMessages {
    fun version(band:Int):ByteArray
    fun start(network:AutoWifiNetwork):ByteArray
    fun startResponse(network:AutoWifiNetwork):ByteArray
    fun info(network:AutoWifiNetwork):ByteArray
    fun versionAccepted(payload:ByteArray):Boolean
    fun status(name:String,payload:ByteArray,getter:String):Int
}

/** The phone must accept the discovery version before we advertise credentials or claim projection. */
class AutoWirelessNegotiation(private val messages:AutoDiscoveryMessages,private val send:(Int,ByteArray)->Unit,
    private val accepted:()->Unit,private val progress:(String)->Unit={}) {
    var verified=false; private set
    private var infoPending=false
    private var responsePending=false
    private var lastStart:Long?=null
    private var activeBefore=false
    private val milestones=mutableSetOf<Int>()
    fun begin(band:Int) { send(4,messages.version(band)) }
    fun receive(message:AutoDiscoveryWire.Message) {
        when(message.type) {
            5 -> {
                check(messages.versionAccepted(message.payload)) { "Phone rejected wireless discovery version" }
                if(!verified) { verified=true; accepted() }
            }
            1 -> if(verified)responsePending=true
            2 -> if(verified)infoPending=true
            6 -> if(verified)check(messages.status("WifiConnectStatus",message.payload,"getConnectStatus")==0) { "Phone failed to join projection Wi-Fi" }
            7 -> if(verified)check(messages.status("WifiStartResponse",message.payload,"getStatus")==0) { "Phone declined wireless projection" }
            8 -> send(9,message.payload)
            10 -> error("Android phone rejected wireless connection")
        }
        if(verified && message.type in listOf(5,6,7) && milestones.add(message.type))progress("discovery-${message.type}")
    }
    fun retransmissionDelay(now:Long):Long=(lastStart?.let { 8000-(now-it) } ?: 8000).coerceAtLeast(1)
    fun networkChanged(network:AutoWifiNetwork?,sessionActive:Boolean,now:Long) {
        if(!verified || network==null)return
        if(activeBefore && !sessionActive)lastStart=null
        activeBefore=sessionActive
        if(infoPending) { send(3,messages.info(network)); infoPending=false }
        if(responsePending) { send(7,messages.startResponse(network)); responsePending=false }
        if(!sessionActive && (lastStart==null || now-lastStart!!>=8000)) {
            send(1,messages.start(network)); lastStart=now
        }
    }
}
