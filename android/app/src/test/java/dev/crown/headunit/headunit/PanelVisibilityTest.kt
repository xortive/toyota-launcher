package dev.crown.headunit.headunit

import org.junit.Assert.*
import org.junit.Test

class PanelVisibilityTest {
    @Test fun panelBlankingHidesVideoWhileAndroidRemainsAwake() {
        val panel=PanelVisibility()
        assertEquals(true,panel.observe(168,1))
        assertEquals(false,panel.observe(3,1))
        assertEquals(false,panel.observe(168,1))
        assertEquals(true,panel.observe(3,0))
    }
    @Test fun wakingPanelDoesNotOverrideAndroidSleep() {
        val panel=PanelVisibility()
        panel.observe(3,1)
        assertEquals(false,panel.observe(168,0))
        assertEquals(false,panel.observe(3,0))
        assertEquals(true,panel.observe(168,1))
    }
    @Test fun eitherObservationOrderProducesSameVisibility() {
        for(blank in 0..1)for(on in 0..1) {
            val first=PanelVisibility(); val second=PanelVisibility()
            first.observe(3,blank); first.observe(168,on)
            second.observe(168,on); second.observe(3,blank)
            assertEquals(blank==0 && on==1,first.visible)
            assertEquals(first.visible,second.visible)
        }
    }
    @Test fun invalidAndUnrelatedFeedbackDoNotInventWake() {
        val panel=PanelVisibility(); panel.observe(3,1)
        assertNull(panel.observe(3,-1)); assertNull(panel.observe(168,2)); assertNull(panel.observe(1,1))
        assertFalse(panel.visible)
    }
}
