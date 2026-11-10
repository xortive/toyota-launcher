package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class AutoReceiverIdentityTest {
    private val identity=AutoReceiverIdentity("Actual vendor","Actual model","Firmware 123","1.2.3","Actual launcher","private fixture ID")
    @Test fun separateVehicleAndHeadunitFieldsMatchNativeConstructor() {
        assertArrayEquals(arrayOf<Any>("","","","private fixture ID",0,"Actual vendor","Actual model","Firmware 123","1.2.3",false,0,"Actual launcher"),identity.arguments(0))
        assertEquals(1,identity.arguments(1)[4])
    }
    @Test fun unknownMetadataDoesNotInventVehicleOrHardware() {
        for(value in listOf(null,"","  ","unknown","UNKNOWN"," null "))assertEquals("",AutoReceiverIdentity.reported(value))
        assertEquals("Actual model",AutoReceiverIdentity.reported(" Actual model "))
        val unknown=AutoReceiverIdentity("","","","","","").arguments(0)
        assertTrue(listOf(0,1,2,3,5,6,7,8,11).all { unknown[it]=="" })
        assertEquals(false,unknown[9])
    }
    @Test fun invalidDriverSideCannotBeAdvertised() {
        for(side in listOf(-1,2,3))assertThrows(IllegalArgumentException::class.java) { identity.arguments(side) }
    }
}
