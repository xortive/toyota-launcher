package dev.crown.headunit.model

import org.junit.Assert.*
import org.junit.Test

class ClimateChangeDetectorTest {
    @Test fun snapshotAndAmplifierChangesDoNotTrigger() {
        val d=ClimateChangeDetector(); val s=VehicleState.demo().copy(profileId=3146167)
        assertFalse(d.changed(s)); assertFalse(d.changed(s))
        assertFalse(d.changed(s.copy(amplifier=s.amplifier+(AmpSetting.VOLUME to AmpValue(12,12)))))
        assertFalse(d.changed(s.copy(profileId=3080631)))
        d.reset(); assertFalse(d.changed(s))
    }
    @Test fun climateChangesTriggerOnceAndUnknownTransitionsDoNot() {
        val d=ClimateChangeDetector(); val s=VehicleState.demo().copy(profileId=3146167)
        d.baseline(s)
        val next=s.copy(passenger=Temperature.Numeric(225))
        assertTrue(d.changed(next)); assertFalse(d.changed(next))
        assertTrue(d.changed(next.copy(fan=7)))
        assertFalse(d.changed(next.copy(fan=null)))
        assertFalse(d.changed(next.copy(fan=7)))
        assertTrue(d.changed(next.copy(fan=7,ac=false)))
    }
}
