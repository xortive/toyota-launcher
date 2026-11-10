package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class AutoWirelessNegotiationTest {
    private val network=AutoWifiNetwork("AP","testonly123","192.168.43.1","12:34:56:78:90:ab",0,1)
    private class Messages:AutoDiscoveryMessages {
        override fun version(band:Int)=byteArrayOf(4,3)
        override fun start(network:AutoWifiNetwork)=byteArrayOf(1)
        override fun startResponse(network:AutoWifiNetwork)=byteArrayOf(7)
        override fun info(network:AutoWifiNetwork)=byteArrayOf(3)
        override fun versionAccepted(payload:ByteArray)=payload.first().toInt()==0
        override fun status(name:String,payload:ByteArray,getter:String)=payload.first().toInt()
    }
    @Test fun delayedApAndPhoneInitiatedRequests() {
        val sent=mutableListOf<Int>(); var claims=0
        val n=AutoWirelessNegotiation(Messages(),{ type,_ -> sent.add(type) },{ claims++ })
        n.begin(0); n.receive(AutoDiscoveryWire.Message(2,byteArrayOf())); n.networkChanged(network,false,0)
        assertEquals(listOf(4),sent)
        n.receive(AutoDiscoveryWire.Message(5,byteArrayOf(0)))
        n.receive(AutoDiscoveryWire.Message(5,byteArrayOf(0)))
        n.receive(AutoDiscoveryWire.Message(2,byteArrayOf())); n.receive(AutoDiscoveryWire.Message(1,byteArrayOf()))
        n.networkChanged(null,false,10); assertEquals(listOf(4),sent)
        n.networkChanged(network,false,20); assertEquals(listOf(4,3,7,1),sent); assertEquals(1,claims)
    }
    @Test fun retriesStopWhileProjectedAndResumeOnDisconnect() {
        val sent=mutableListOf<Int>(); val n=AutoWirelessNegotiation(Messages(),{ type,_ -> sent.add(type) },{})
        n.receive(AutoDiscoveryWire.Message(5,byteArrayOf(0)))
        n.networkChanged(network,false,0); n.networkChanged(network,false,7999); n.networkChanged(network,false,8000)
        n.networkChanged(network,true,16000); n.networkChanged(network,true,32000)
        assertEquals(listOf(1,1),sent)
        n.networkChanged(network,false,32001); assertEquals(listOf(1,1,1),sent)
    }
    @Test(expected=IllegalStateException::class) fun rejectedVersionNeverClaims() {
        val n=AutoWirelessNegotiation(Messages(),{ _,_ -> },{ fail("Rejected phone must not claim projection") })
        n.receive(AutoDiscoveryWire.Message(5,byteArrayOf(-1)))
    }
    @Test fun pingsDoNotPostponeRetransmissionAndDuplicateResponsesAreNotProgress() {
        val sent=mutableListOf<Int>(); val progress=mutableListOf<String>()
        val n=AutoWirelessNegotiation(Messages(),{ type,_ -> sent.add(type) },{},progress::add)
        n.begin(0); n.receive(AutoDiscoveryWire.Message(5,byteArrayOf(0))); n.networkChanged(network,false,0)
        n.receive(AutoDiscoveryWire.Message(8,byteArrayOf(1))); n.networkChanged(network,false,7999)
        assertEquals(1,n.retransmissionDelay(7999)); n.networkChanged(network,false,8000)
        assertEquals(2,sent.count { it==1 })
        n.receive(AutoDiscoveryWire.Message(5,byteArrayOf(0)))
        assertEquals(listOf("discovery-5"),progress)
    }
    @Test fun onlyPeersInActualApSubnet() {
        assertTrue(network.accepts("192.168.43.8")); assertFalse(network.accepts("192.168.1.8"))
        assertFalse(network.accepts(network.ip)); assertFalse(network.accepts("garbage"))
        val n=AutoWifiNetwork("AP","testonly123","192.168.43.129","12:34:56:78:90:ab",0,1,25)
        assertTrue(n.accepts("192.168.43.130")); assertFalse(n.accepts("192.168.43.5"))
    }
    @Test(expected=IllegalArgumentException::class) fun placeholderBssidRejected() { AutoWifiNetwork("AP","testonly123","192.168.43.1","02:00:00:00:00:00",0,1) }
    @Test fun credentialsNeverAppearInToString() { assertFalse(network.toString().contains("testonly")) }
}
