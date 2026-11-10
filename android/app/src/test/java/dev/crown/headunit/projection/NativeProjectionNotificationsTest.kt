package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class NativeProjectionNotificationsTest {
    @Test fun callNotificationRetainsDistinctFactoryStatesAndLegacyBooleanMeaning() {
        for(state in listOf(-1,0,1,2,3)) {
            val event=NativeProjectionNotifications.integer(107,state) as NativeProjectionNotification.Call
            assertEquals(state,event.state)
            assertEquals(state>0,event.active)
        }
        assertEquals(NativeProjectionNotification.Call(1),NativeProjectionNotification.Call(true))
        assertEquals(NativeProjectionNotification.Call(0),NativeProjectionNotification.Call(false))
    }
    @Test fun factoryEventEnvelopeRoutesRecoveredActionsRatherThanInventingFailure() {
        assertEquals(NativeProjectionNotification.WirelessRequest(true),NativeProjectionNotifications.nativeEvent105(3,1))
        assertEquals(NativeProjectionNotification.WirelessRequest(false),NativeProjectionNotifications.nativeEvent105(3,2))
        val actions=mapOf(10 to NativeProjectionNotification.ReturnHome,
            11 to NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.OPEN),
            12 to NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CLOSE),
            14 to NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CUT),
            15 to NativeProjectionNotification.ReturnProjection,
            16 to NativeProjectionNotification.Hotspot(true),17 to NativeProjectionNotification.Hotspot(false))
        actions.forEach { (value,event) -> assertEquals(event,NativeProjectionNotifications.nativeEvent105(4,value)) }
        assertEquals(NativeProjectionNotification.UsbStartRequest,NativeProjectionNotifications.nativeEvent105(7,1))
        assertTrue(actions.values.none { it is NativeProjectionNotification.Connection })
    }
    @Test fun unknownReceiverEventsKeepOnlyNumericDiagnosticMetadata() {
        assertEquals(NativeProjectionNotification.Diagnostic(105,99,12),NativeProjectionNotifications.nativeEvent105(99,12))
        assertEquals(NativeProjectionNotification.Diagnostic(105,4,13),NativeProjectionNotifications.nativeEvent105(4,13))
        assertEquals(NativeProjectionNotification.Diagnostic(105,7,0),NativeProjectionNotifications.nativeEvent105(7,0))
        assertEquals(NativeProjectionNotification.Diagnostic(106,4),NativeProjectionNotifications.diagnostic106(4))
    }
    @Test fun wirelessRequestIsExactlyOne() {
        assertEquals(NativeProjectionNotification.WirelessRequest(true),NativeProjectionNotifications.integer(109,1))
        assertEquals(NativeProjectionNotification.WirelessRequest(false),NativeProjectionNotifications.integer(109,2))
        assertEquals(NativeProjectionNotification.Connection(4),NativeProjectionNotifications.integer(100,4))
    }
    @Test fun bluetoothControlPrefixesMatchFactoryAndUnknownDoesNotLeakPayload() {
        assertEquals(NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.OPEN),NativeProjectionNotifications.bluetoothCommand("AT#SPsuffix"))
        assertEquals(NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CLOSE),NativeProjectionNotifications.bluetoothCommand("AT#SH"))
        assertEquals(NativeProjectionNotification.BluetoothControl(ProjectionBluetoothControl.CUT),NativeProjectionNotifications.bluetoothCommand("AT#CD"))
        val unknown=NativeProjectionNotifications.bluetoothCommand("private-payload") as NativeProjectionNotification.CapabilityError
        assertFalse(unknown.capability.contains("private-payload"))
    }
    @Test fun hotspotCapabilityAndBluetoothAreDistinctFromConnected() {
        val events=NativeProjectionNotifications.bundle(mapOf("\$CarPlay.WifiApCtl" to 1,"\$CarPlay.PhoneCpState" to 4,"\$CarPlay.ConnectState" to 4,"\$CarPlay.AudioState" to 1))
        assertTrue(events.contains(NativeProjectionNotification.Hotspot(true)))
        assertTrue(events.none { it is NativeProjectionNotification.Connection })
        assertEquals(listOf(NativeProjectionNotification.Hotspot(false)),NativeProjectionNotifications.bundle(mapOf("\$CarPlay.WifiApCtl" to 0)))
        assertTrue(NativeProjectionNotifications.bundle(mapOf("unknown" to 4)).isEmpty())
    }
}
