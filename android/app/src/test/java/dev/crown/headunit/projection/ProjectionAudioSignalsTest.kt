package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class ProjectionAudioSignalsTest {
    @Test fun overlappingGuidanceAndAssistantKeepVoiceRoutingUntilBothStop() {
        val signals=ProjectionAudioSignals()
        assertTrue(signals.update("assistant",true)); assertTrue(signals.update("voice1",true))
        assertTrue(signals.update("voice1",false)); assertFalse(signals.update("assistant",false))
    }
    @Test fun disconnectClearsEveryChannel() {
        val signals=ProjectionAudioSignals(); signals.update("voice2",true)
        assertFalse(signals.update("reset",false)); assertFalse(signals.update("voice1",false))
    }
}
