package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class ProjectionAudioPolicyTest {
    private var clock=0L
    private fun policy()=ProjectionAudioPolicy { clock }

    @Test fun guidanceDucksRadioWithoutSelectingProjectionOrTakingMediaFocus() {
        val p=policy()
        val update=p.navigation(true)
        assertEquals(listOf(ProjectionAudioRoute(157,true)),update.routes)
        assertTrue(update.snapshot.navigationFocus)
        assertFalse(update.snapshot.projectionSelected)
        assertFalse(update.snapshot.mediaFocus)
    }
    @Test fun mediaOffDropsFocusAndReleasesMixerAfterFactoryGrace() {
        val p=policy(); p.source(true); p.media(true)
        val off=p.media(false)
        assertFalse(off.snapshot.mediaFocus); assertFalse(off.snapshot.navigationFocus)
        assertTrue(off.snapshot.navigationRoute); assertEquals(3000L,off.releaseDeadline)
        clock=2999; assertTrue(p.expire().routes.isEmpty())
        clock=3000; assertEquals(listOf(ProjectionAudioRoute(157,false)),p.expire().routes)
    }
    @Test fun duplicateOffDoesNotKeepExtendingGrace() {
        val p=policy(); p.navigation(true); p.navigation(false)
        clock=2000; assertEquals(3000L,p.navigation(false).releaseDeadline)
        clock=3000; assertFalse(p.expire().snapshot.navigationRoute)
    }
    @Test fun promptStartingDuringGraceCancelsPendingRelease() {
        val p=policy(); p.navigation(true); p.navigation(false)
        clock=2500; val on=p.navigation(true)
        assertNull(on.releaseDeadline); assertTrue(on.routes.isEmpty())
        clock=3000; assertTrue(p.expire().snapshot.navigationRoute)
        clock=3500; assertEquals(6500L,p.navigation(false).releaseDeadline)
    }
    @Test fun overlappingNavigationChannelsHoldRouteUntilLastPromptEnds() {
        val p=policy(); p.navigation(true,"native"); p.navigation(true,"aa-guidance")
        assertTrue(p.navigation(false,"native").snapshot.navigationFocus)
        assertNull(p.expire().releaseDeadline)
        assertEquals(3000L,p.navigation(false,"aa-guidance").releaseDeadline)
    }
    @Test fun mediaOffCannotCancelGuidanceAndGuidanceOffCannotCancelMedia() {
        val p=policy(); p.source(true); p.media(true); p.navigation(true)
        assertTrue(p.media(false).snapshot.navigationRoute)
        assertNull(p.expire().releaseDeadline)
        p.media(true)
        assertNull(p.navigation(false).releaseDeadline)
    }
    @Test fun unsolicitedMediaCannotTakeRadioAudio() {
        val p=policy()
        val update=p.media(true)
        assertTrue(update.routes.isEmpty()); assertFalse(update.snapshot.mediaFocus)
        assertFalse(update.snapshot.navigationRoute)
        assertEquals(listOf(ProjectionAudioRoute(157,true)),p.source(true).routes)
    }
    @Test fun choosingRadioWhilePromptIsActivePreservesOnlyTemporaryGuidance() {
        val p=policy(); p.source(true); p.media(true); p.navigation(true)
        val radio=p.source(false)
        assertFalse(radio.snapshot.mediaFocus); assertTrue(radio.snapshot.navigationFocus)
        assertTrue(radio.snapshot.navigationRoute); assertNull(radio.releaseDeadline)
        assertEquals(3000L,p.navigation(false).releaseDeadline)
    }
    @Test fun voiceCallAndGuidanceHaveIndependentRelease() {
        val p=policy(); p.navigation(true)
        assertEquals(listOf(ProjectionAudioRoute(156,true)),p.voice(true).routes)
        assertEquals(listOf(ProjectionAudioRoute(159,true)),p.call(true).routes)
        val voiceEnd=p.voice(false)
        assertTrue(voiceEnd.snapshot.callRoute); assertTrue(voiceEnd.snapshot.navigationRoute)
        val callEnd=p.call(false)
        assertFalse(callEnd.snapshot.callRoute); assertTrue(callEnd.snapshot.navigationRoute)
        p.navigation(false); clock=3000
        val done=p.expire().snapshot
        assertFalse(done.navigationRoute); assertFalse(done.voiceRoute); assertFalse(done.callRoute)
    }
    @Test fun overlappingVoiceChannelsAndCallsDoNotReleaseEachOther() {
        val p=policy(); p.voice(true,"assistant"); p.voice(true,"voice2")
        assertTrue(p.voice(false,"assistant").snapshot.voiceFocus)
        assertFalse(p.voice(false,"voice2").snapshot.voiceFocus)
        p.call(true,"native"); p.call(true,"aa")
        assertTrue(p.call(false,"native").snapshot.callActive)
        assertFalse(p.call(false,"aa").snapshot.callActive)
    }
    @Test fun disconnectReleasesAllRoutesImmediatelyAndStaleTimerCannotDuckAgain() {
        val p=policy(); p.source(true); p.media(true); p.voice(true); p.call(true); p.navigation(true)
        val done=p.reset()
        assertEquals(setOf(ProjectionAudioRoute(156,false),ProjectionAudioRoute(159,false),ProjectionAudioRoute(157,false)),done.routes.toSet())
        assertNull(done.releaseDeadline)
        clock=9999; assertTrue(p.expire().routes.isEmpty()); assertFalse(p.expire().snapshot.navigationRoute)
    }
    @Test fun musicOwnershipSurvivesNativeOffOnAndGraceExpiry() {
        val p=policy(); p.source(true); p.media(true)
        fun plan()=ProjectionFocusPlan.from(p.snapshot,true,false,true)
        assertTrue(plan().music); assertTrue(plan().auxiliary); assertFalse(plan().guidance)
        p.media(false)
        assertTrue(plan().music); assertFalse(plan().auxiliary)
        clock=3000; p.expire(); assertTrue(plan().music)
        p.media(true); assertTrue(plan().music); assertTrue(plan().auxiliary)
    }
    @Test fun radioSelectionReleasesMusicButKeepsGuidance() {
        val p=policy(); p.source(true); p.media(true); p.navigation(true); p.source(false)
        val plan=ProjectionFocusPlan.from(p.snapshot,true,false,true)
        assertFalse(plan.music); assertFalse(plan.auxiliary); assertTrue(plan.guidance)
    }
    @Test fun speechRetainsExistingMusicOwnerButDefersNewOwner() {
        val p=policy(); p.source(true); p.media(true); p.voice(true)
        val held=ProjectionFocusPlan.from(p.snapshot,true,false,true)
        assertTrue(held.music); assertTrue(held.speech); assertFalse(held.auxiliary)
        assertFalse(ProjectionFocusPlan.from(p.snapshot,true,false,false).music)
        p.voice(false)
        assertTrue(ProjectionFocusPlan.from(p.snapshot,true,false,false).music)
    }
    @Test fun androidAutoKeepsGalAsSoleFullMusicOwner() {
        val p=policy(); p.source(true); p.media(true)
        val plan=ProjectionFocusPlan.from(p.snapshot,true,true,false)
        assertFalse(plan.music); assertTrue(plan.auxiliary)
    }
    @Test fun disconnectReleasesEveryFocusRole() {
        val p=policy(); p.source(true); p.media(true); p.navigation(true); p.call(true)
        assertEquals(ProjectionFocusPlan(false,false,false,false),ProjectionFocusPlan.from(p.snapshot,false,false,true))
    }
}
