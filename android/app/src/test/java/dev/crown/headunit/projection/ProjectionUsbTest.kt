package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class ProjectionUsbTest {
    @Test fun onlyAccessoryIdsWithDataEndpointsAreAndroidAuto() {
        for(product in listOf(0x2d00,0x2d01,0x2d04,0x2d05))assertTrue(ProjectionUsb.accessory(0x18d1,product))
        assertFalse(ProjectionUsb.accessory(0x18d1,0x2d02)); assertFalse(ProjectionUsb.accessory(0x1234,0x2d00))
    }
    @Test fun androidMtpAndCompositeAdbPhonesCanNegotiate() {
        assertTrue(ProjectionUsb.candidate(0x04e8,0x6860,listOf(6,255)))
        assertTrue(ProjectionUsb.candidate(0x18d1,0x2d01,listOf(255,255)))
    }
    @Test fun neverSendAccessorySetupToAppleStorageOrPeripherals() {
        for(classes in listOf(listOf(3),listOf(8),listOf(9),listOf(1),listOf(224,255),emptyList()))
            assertFalse(ProjectionUsb.candidate(0x1234,1,classes))
        assertFalse(ProjectionUsb.candidate(0x05ac,1,listOf(6,255)))
    }
    @org.junit.Test fun appleComputerIsNotAProjectionPhone() {
        org.junit.Assert.assertTrue(ProjectionUsb.applePhone(0x05ac,0x12a8))
        org.junit.Assert.assertFalse(ProjectionUsb.applePhone(0x05ac,0x1902))
        org.junit.Assert.assertFalse(ProjectionUsb.applePhone(0x18d1,0x12a8))
    }
}
