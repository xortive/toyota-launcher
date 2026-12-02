package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class HotspotPolicyTest {
    @Test fun projectionUsesFiveGhzChannelsLegalInTheRegion() {
        val us=WifiRegions.find("US"); val de=WifiRegions.find("DE")
        assertEquals(HotspotPolicy.Radio(1,36),HotspotPolicy.radio(us,-1))
        assertEquals(HotspotPolicy.Radio(1,165),HotspotPolicy.radio(us,165))
        assertEquals(HotspotPolicy.Radio(1,36),HotspotPolicy.radio(us,52)) // DFS channel
        assertEquals(HotspotPolicy.Radio(1,36),HotspotPolicy.radio(de,149)) // UNII-3 is not open for this in Germany
        assertEquals(HotspotPolicy.Radio(1,44),HotspotPolicy.radio(de,44))
    }
    @Test fun unknownStoredRegionFallsBackToUnitedStates() {
        assertEquals("US",WifiRegions.find("XX").code)
        assertEquals("US",WifiRegions.find(null).code)
    }
    @Test fun validSavedCredentialsArePreservedAndUtf8SsidIsBounded() {
        assertTrue(HotspotPolicy.validCredentials("Saved AP","savedpassword"))
        assertFalse(HotspotPolicy.validCredentials("AP","short"))
        assertFalse(HotspotPolicy.validCredentials("界".repeat(11),"savedpassword"))
    }
}
