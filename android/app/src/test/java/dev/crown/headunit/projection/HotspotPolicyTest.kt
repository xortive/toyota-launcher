package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class HotspotPolicyTest {
    @Test fun projectionPrefersSupportedFiveGhzAndPreservesUsableChannels() {
        assertEquals(HotspotPolicy.Radio(1,36),HotspotPolicy.radio(0,true))
        assertEquals(HotspotPolicy.Radio(1,149),HotspotPolicy.radio(149,true))
        assertEquals(HotspotPolicy.Radio(1,36),HotspotPolicy.radio(11,true))
        assertEquals(HotspotPolicy.Radio(1,36),HotspotPolicy.radio(165,true))
        assertEquals(HotspotPolicy.Radio(0,1),HotspotPolicy.radio(149,false))
        assertEquals(HotspotPolicy.Radio(0,11),HotspotPolicy.radio(11,false))
    }
    @Test fun validSavedCredentialsArePreservedAndUtf8SsidIsBounded() {
        assertTrue(HotspotPolicy.validCredentials("Saved AP","savedpassword"))
        assertFalse(HotspotPolicy.validCredentials("AP","short"))
        assertFalse(HotspotPolicy.validCredentials("界".repeat(11),"savedpassword"))
    }
}
