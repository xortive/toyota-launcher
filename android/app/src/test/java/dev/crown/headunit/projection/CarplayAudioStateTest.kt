package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class CarplayAudioStateTest {
    @Test fun factoryMixingAndPlaybackFlagsAreSeparateAndUnknownFlagsAreIgnored() {
        assertEquals(CarplayAudioState.Mixing(false),CarplayAudioState.decode(0))
        assertEquals(CarplayAudioState.Mixing(true),CarplayAudioState.decode(1))
        assertEquals(CarplayAudioState.Playback(false),CarplayAudioState.decode(2048))
        assertEquals(CarplayAudioState.Playback(true),CarplayAudioState.decode(2049))
        assertNull(CarplayAudioState.decode(2));assertNull(CarplayAudioState.decode(-1))
        // Factory selects by the low 12 bits but compares the whole value for true.
        assertEquals(CarplayAudioState.Mixing(false),CarplayAudioState.decode(4097))
    }
    private class Fixture {
        var clock=0L
        val policy=ProjectionAudioPolicy {clock}
        val mixer=ProjectionMixerRoutes()
        val writes=mutableListOf<ProjectionAudioRoute>()
        init {policy.source(true)}
        fun state(raw:Int) {
            val decoded=CarplayAudioState.decode(raw)
            if(decoded is CarplayAudioState.Mixing) {
                policy.media(decoded.active,restartGrace=!decoded.active)
                writes+=mixer.reconcile(ProjectionMixerCapability.ENABLED,policy.snapshot,decoded.active)
            }
        }
        fun tick(time:Long) {clock=time;policy.expire();writes+=mixer.reconcile(ProjectionMixerCapability.ENABLED,policy.snapshot)}
    }
    @Test fun playbackStatusAloneNeverStartsAttenuationOrTemporaryFocus() {
        val f=Fixture();f.state(2049);f.tick(60000);f.state(2048);f.tick(120000)
        assertTrue(f.writes.isEmpty());assertFalse(f.policy.snapshot.navigationRoute)
        val focus=ProjectionFocusPlan.from(f.policy.snapshot,true,false,true)
        assertTrue(focus.music);assertFalse(focus.guidance);assertFalse(focus.auxiliary)
    }
    @Test fun playbackStatusCannotHoldTheMixerAfterNativeAudioStops() {
        val f=Fixture();f.state(1);f.state(2049);f.state(0)
        f.clock=1000;f.state(2049);assertEquals(3000L,f.policy.expire().releaseDeadline)
        f.tick(3000)
        assertEquals(listOf(ProjectionAudioRoute(157,true),ProjectionAudioRoute(157,false)),f.writes)
        assertFalse(f.policy.snapshot.navigationFocus)
        assertTrue(ProjectionFocusPlan.from(f.policy.snapshot,true,false,true).music)
    }
    @Test fun playbackStopCannotStopAnActualNativeMixingChannel() {
        val f=Fixture();f.state(1);f.state(2048);f.tick(60000)
        assertEquals(listOf(ProjectionAudioRoute(157,true)),f.writes)
        assertTrue(f.policy.snapshot.navigationRoute);assertNull(f.policy.expire().releaseDeadline)
    }
    @Test fun onlyActualNativeOnReportsRenewTheRouteWithoutPeriodicHeartbeats() {
        val f=Fixture();f.state(1);f.clock=20000;f.state(2049);f.tick(60000)
        assertEquals(1,f.writes.size)
        f.state(1);assertEquals(listOf(ProjectionAudioRoute(157,true),ProjectionAudioRoute(157,true)),f.writes)
        val unavailable=ProjectionMixerRoutes()
        assertTrue(unavailable.reconcile(ProjectionMixerCapability.UNKNOWN,f.policy.snapshot,true).isEmpty())
    }
    @Test fun duplicateNativeOffRearmsFactoryGraceButPlaybackNotificationsDoNot() {
        val f=Fixture();f.state(1);f.state(0);f.clock=2000;f.state(0)
        assertEquals(5000L,f.policy.expire().releaseDeadline)
        f.clock=2500;f.state(2049);assertEquals(5000L,f.policy.expire().releaseDeadline)
        f.tick(4999);assertEquals(1,f.writes.size)
        f.tick(5000);assertEquals(ProjectionAudioRoute(157,false),f.writes.last())
    }
}
