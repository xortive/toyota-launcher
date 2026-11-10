package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class AndroidAutoDisplayTest {
    @Test fun climateStripIsNegotiatedAsMarginsWithoutStretching() {
        val display=AndroidAutoDisplay()
        assertEquals(720,display.codedHeight); assertEquals(88,display.heightMargin); assertEquals(44,display.topMargin)
        assertEquals(0f to 44f,display.touch(0f,0f,1280,632))
        assertEquals(1279f to 675f,display.touch(1280f,632f,1280,632))
    }
    @Test fun scaledScreenTouchKeepsEncodedCoordinateSpace() {
        assertEquals(640f to 360f,AndroidAutoDisplay().touch(480f,237f,960,474))
    }
    @Test(expected=IllegalArgumentException::class) fun oddMarginCannotBeSplit() { AndroidAutoDisplay(height=633) }
}
