package dev.crown.headunit.model

import org.junit.Assert.*
import org.junit.Test

class TemperatureDisplayTest {
    @Test fun fahrenheitSetpointsFollowEveryVehicleStep() {
        val parser=FytFeedback()
        assertEquals("LO",TemperatureDisplay.label(parser.temperature(-2),TemperatureUnit.FAHRENHEIT))
        for(index in 1..30) {
            assertEquals((65+index).toString(),TemperatureDisplay.label(parser.temperature(index),TemperatureUnit.FAHRENHEIT))
            assertEquals(parser.temperature(index).label(),TemperatureDisplay.label(parser.temperature(index),TemperatureUnit.CELSIUS))
        }
        assertEquals("HI",TemperatureDisplay.label(parser.temperature(-3),TemperatureUnit.FAHRENHEIT))
        assertEquals("—",TemperatureDisplay.label(Temperature.Unknown,TemperatureUnit.FAHRENHEIT))
        val lowest=VehicleState(passenger=Temperature.Low)
        assertEquals("66",TemperatureDisplay.label(lowest.simulate(VehicleAction.TemperatureStep(true,1)).passenger,TemperatureUnit.FAHRENHEIT))
        assertEquals(Temperature.Low,lowest.simulate(VehicleAction.TemperatureStep(true,1)).simulate(VehicleAction.TemperatureStep(true,-1)).passenger)
    }
    @Test fun ambientUsesPhysicalConversionRatherThanSetpointScale() {
        assertEquals("63",TemperatureDisplay.ambient(17.0,TemperatureUnit.FAHRENHEIT))
        assertEquals("32",TemperatureDisplay.ambient(0.0,TemperatureUnit.FAHRENHEIT))
        assertEquals("17.0",TemperatureDisplay.ambient(17.0,TemperatureUnit.CELSIUS))
        assertEquals("—",TemperatureDisplay.ambient(null,TemperatureUnit.FAHRENHEIT))
    }
}
