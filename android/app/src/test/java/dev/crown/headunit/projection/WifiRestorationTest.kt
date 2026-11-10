package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class WifiRestorationTest {
    @Test fun initiallyEnabledWifiIsRestoredOnlyAfterFinalCancellation() {
        val wifi=WifiRestoration(); wifi.takeover(true); assertFalse(wifi.shouldEnable)
        wifi.end(true); assertFalse(wifi.shouldEnable)
        wifi.takeover(false); wifi.end(false); assertTrue(wifi.shouldEnable)
        wifi.observedEnabled(); assertFalse(wifi.shouldEnable); assertFalse(wifi.required)
    }
    @Test fun initiallyDisabledWifiStaysDisabled() {
        val wifi=WifiRestoration(); wifi.takeover(false); wifi.end(false); assertFalse(wifi.shouldEnable)
    }
    @Test fun cancellingInFlightDisableAndServiceRecreationRetainOriginalWifiState() {
        val old=WifiRestoration(); old.takeover(true); old.end(false); assertTrue(old.shouldEnable)
        val recreated=WifiRestoration(old.required); recreated.end(false); assertTrue(recreated.shouldEnable)
        recreated.takeover(false); assertFalse(recreated.shouldEnable)
        recreated.end(false); assertTrue(recreated.shouldEnable)
    }
}
