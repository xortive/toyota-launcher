package dev.crown.headunit.model

import org.junit.Assert.*
import org.junit.Test

class FeedbackTest {
    @Test fun ambientDecodesBiasedTenthsAndUnitFlag() {
        assertNull(AmbientTemperature.celsius(null))
        assertNull(AmbientTemperature.celsius(0))
        assertNull(AmbientTemperature.celsius(-1))
        assertEquals(-40.0, AmbientTemperature.celsius(600)!!, 0.001)
        assertEquals(0.0, AmbientTemperature.celsius(1000)!!, 0.001)
        assertEquals(25.5, AmbientTemperature.celsius(1255)!!, 0.001)
        assertEquals(0.0, AmbientTemperature.celsius(0x10000000 or 1320)!!, 0.001)
        assertEquals(25.0, AmbientTemperature.celsius(0x10000000 or 1770)!!, 0.001)
    }
    @Test fun amplifier255NeverBecomesAnAdjustment() {
        val parser = FytFeedback()
        val valid = parser.apply(VehicleState(), 142, intArrayOf(52))
        val invalid = parser.apply(valid, 142, intArrayOf(255))
        val volume = invalid.amplifier.getValue(AmpSetting.VOLUME)
        assertNull(volume.current)
        assertEquals(52, volume.lastValid)
        assertNull(volume.adjusted(1, AmpSetting.VOLUME))
        assertNull(volume.adjusted(-1, AmpSetting.VOLUME))
        assertEquals(invalid, invalid.simulate(VehicleAction.AmplifierStep(AmpSetting.VOLUME, -1)))
        assertEquals(40, parser.apply(invalid, 142, intArrayOf(40)).amplifier.getValue(AmpSetting.VOLUME).current)
    }
    @Test fun is300TemperatureIndicesMatchStockRenderer() {
        val parser = FytFeedback()
        assertEquals("20.0", parser.temperature(5).label())
        assertEquals("25.5", parser.temperature(16).label())
        assertEquals("18.0", parser.temperature(1).label())
        assertEquals("32.5", parser.temperature(30).label())
        assertEquals(Temperature.Unknown, parser.temperature(255))
        assertEquals(Temperature.Unknown, parser.temperature(31))
        assertEquals(Temperature.Low, parser.temperature(-2))
        assertEquals(Temperature.High, parser.temperature(-3))
        assertEquals(Temperature.Unknown, parser.temperature(-1))
        parser.unit = TemperatureUnit.FAHRENHEIT
        assertEquals("68.0", parser.temperature(5).label())
        assertEquals("77.0", parser.temperature(16).label())
        assertEquals(Temperature.Unknown, parser.temperature(255))
    }
    @Test fun frontDefrostIsIndependentFromAirflow() {
        val p = FytFeedback()
        var state = VehicleState()
        for ((code, value) in listOf(18 to 1, 19 to 0, 20 to 1, 15 to 0)) state = p.apply(state,code,intArrayOf(value))
        assertEquals(Airflow.FEET_WINDSHIELD,state.airflow)
        assertEquals(false,state.frontDefrost)
        state = p.apply(state,15,intArrayOf(1))
        assertEquals(true,state.frontDefrost)
        assertEquals(Airflow.FEET_WINDSHIELD,state.airflow)
    }
    @Test fun invalidFlagsAndFanBecomeUnknown() {
        val p=FytFeedback()
        assertNull(p.apply(VehicleState.demo(),21,intArrayOf(255)).fan)
        assertNull(p.apply(VehicleState.demo(),11,intArrayOf(2)).ac)
        assertEquals(VehicleState(),p.apply(VehicleState(),27,null))
        assertNull(p.apply(VehicleState(),138,intArrayOf(2)).asl)
    }
    @Test fun rightHandDriveAndReverseSideMapping() {
        for (reverse in listOf(false,true)) {
            val parser=FytFeedback(reverseSides=reverse)
            val driverCode=if(reverse) 28 else 27
            val passengerCode=if(reverse) 27 else 28
            val driver=parser.apply(VehicleState(),driverCode,intArrayOf(16))
            assertEquals(Temperature.Numeric(255),driver.driver)
            assertEquals(Temperature.Unknown,driver.passenger)
            val both=parser.apply(driver,passengerCode,intArrayOf(5))
            assertEquals(Temperature.Numeric(255),both.driver)
            assertEquals(Temperature.Numeric(200),both.passenger)
            val passengerOnly=parser.apply(VehicleState(),passengerCode,intArrayOf(-2))
            assertEquals(Temperature.Unknown,passengerOnly.driver)
            assertEquals(Temperature.Low,passengerOnly.passenger)
        }
    }
    @Test fun zonesReDecodeRawCallbacksAfterSwapOrUnitChange() {
        val parser=FytFeedback()
        val raw=mapOf(27 to intArrayOf(16),28 to intArrayOf(5))
        val state=parser.apply(parser.apply(VehicleState().copy(fan=3),27,raw[27]),28,raw[28])
        parser.reverseSides=true
        val swapped=parser.zones(state,raw)
        assertEquals(Temperature.Numeric(200),swapped.driver)
        assertEquals(Temperature.Numeric(255),swapped.passenger)
        assertEquals(3,swapped.fan)
        parser.unit=TemperatureUnit.FAHRENHEIT
        assertEquals(Temperature.Numeric(770,TemperatureUnit.FAHRENHEIT),parser.zones(swapped,raw).passenger)
        val driverOnly=parser.zones(state,mapOf(28 to intArrayOf(-3)))
        assertEquals(Temperature.High,driverOnly.driver)
        assertEquals(Temperature.Unknown,driverOnly.passenger)
    }
    @Test fun demoDualOffCopiesRightDriverSetpointOntoPassenger() {
        for (driver in listOf(Temperature.Numeric(235), Temperature.Low, Temperature.High)) {
            val separate=VehicleState.demo().copy(driver=driver,passenger=Temperature.Numeric(205))
            val linked=separate.simulate(VehicleAction.Toggle(ToggleControl.DUAL))
            assertEquals(false,linked.dual)
            assertEquals(driver,linked.driver)
            assertEquals(driver,linked.passenger)
            val separateAgain=linked.simulate(VehicleAction.Toggle(ToggleControl.DUAL))
            assertEquals(true,separateAgain.dual)
            assertEquals(driver,separateAgain.driver)
            assertEquals(driver,separateAgain.passenger)
        }
    }
    @Test fun demoDriverChangesBothTemperaturesOnlyWhenDualIsOff() {
        val separate=VehicleState.demo().copy(driver=Temperature.Numeric(235),passenger=Temperature.Numeric(205))
        val independent=separate.simulate(VehicleAction.TemperatureStep(false,1))
        assertEquals(Temperature.Numeric(240),independent.driver)
        assertEquals(separate.passenger,independent.passenger)
        val linked=separate.simulate(VehicleAction.Toggle(ToggleControl.DUAL))
            .simulate(VehicleAction.TemperatureStep(false,-1))
        assertEquals(Temperature.Numeric(230),linked.driver)
        assertEquals(linked.driver,linked.passenger)
    }
    @Test fun liveDualFeedbackWaitsForVehicleTemperatureReports() {
        val separate=VehicleState.demo().copy(driver=Temperature.Numeric(235),passenger=Temperature.Numeric(205))
        val linked=FytFeedback().apply(separate,14,intArrayOf(0))
        assertEquals(false,linked.dual)
        assertEquals(separate.driver,linked.driver)
        assertEquals(separate.passenger,linked.passenger)
    }
    @Test fun demoLimitsAndDiscreteAsl() {
        var s=VehicleState.demo()
        repeat(100) { s=s.simulate(VehicleAction.TemperatureStep(true,-1)) }
        assertEquals(Temperature.Low,s.passenger)
        assertEquals("18.0",s.simulate(VehicleAction.TemperatureStep(true,1)).passenger.label())
        repeat(100) { s=s.simulate(VehicleAction.FanStep(1)) }
        assertEquals(7,s.fan)
        assertEquals(true,s.simulate(VehicleAction.Asl(true)).asl)
    }
}
