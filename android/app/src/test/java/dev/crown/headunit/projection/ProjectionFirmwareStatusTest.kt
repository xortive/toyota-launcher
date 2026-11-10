package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class ProjectionFirmwareStatusTest {
    private val writes=mutableListOf<ProjectionFirmwareWrite>()
    private val policy=ProjectionFirmwareStatus(writes::add)
    private fun state(transport:ProjectionTransport,phase:ProjectionPhase)=policy.transition(ProjectionState(1,transport,phase))
    private fun lastProperty(name:String)=writes.filterIsInstance<ProjectionFirmwareWrite.Property>().last { it.name==name }.value
    private fun lastCommand(command:Int)=writes.filterIsInstance<ProjectionFirmwareWrite.Command>().last { it.command==command }.values

    @Test fun detailedCallStatesAreNotCollapsedToActiveBoolean() {
        listOf(-1,0,1,2,3,99).forEach { raw -> policy.call(raw); assertEquals(listOf(if(raw in 1..2)raw else 0),lastCommand(170)) }
    }
    @Test fun allFourTransportModesMatchFactoryPublication() {
        listOf(ProjectionTransport.CARPLAY_USB,ProjectionTransport.CARPLAY_WIFI,ProjectionTransport.AUTO_USB,ProjectionTransport.AUTO_WIFI).forEachIndexed { mode,transport ->
            state(transport,ProjectionPhase.CONNECTED)
            assertEquals(listOf(mode,5),lastCommand(182))
            assertEquals(if(transport.auto)"2" else "1",lastProperty(ProjectionFirmwareStatus.TYPE))
        }
    }
    @Test fun nativeConnectionMapsEveryKnownFactoryLinkState() {
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.WAITING_FOR_PHONE)
        listOf(3,4,6,7,5).forEachIndexed { native,link -> policy.nativeConnection(native); assertEquals(listOf(if(native==0)-1 else 1,link),lastCommand(182)) }
        val before=writes.toList(); policy.nativeConnection(99); assertEquals(before,writes)
    }
    @Test fun playbackAudioAndMetadataDriveSharedFactoryMediaPropertyBeforeMetadataReady() {
        state(ProjectionTransport.CARPLAY_USB,ProjectionPhase.CONNECTED)
        policy.audio(2049); assertEquals("true",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
        policy.playback(2); assertEquals("false",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
        policy.playback(1); assertEquals("true",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
        policy.audio(2048); assertEquals("false",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
        val before=writes.toList(); policy.audio(1); policy.playback(99); assertEquals(before,writes)
    }
    @Test fun metadataReadyPreventsAudioFlagsFromOverwritingNewerPlaybackStatus() {
        state(ProjectionTransport.CARPLAY_USB,ProjectionPhase.CONNECTED)
        policy.audio(2049);policy.nowPlayingReady();policy.playback(2)
        val before=writes.toList();policy.audio(2049);assertEquals(before,writes)
        assertEquals("false",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
        policy.playback(1);policy.audio(2048)
        assertEquals("true",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
    }
    @Test fun metadataOwnershipRetiresOnDisconnectAndOnNewAttempt() {
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.CONNECTED)
        policy.nowPlayingReady();policy.playback(2);policy.nativeConnection(0);policy.audio(2049)
        assertEquals("true",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
        policy.nowPlayingReady();policy.playback(2)
        policy.transition(ProjectionState(2,ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.CONNECTED))
        policy.audio(2049);assertEquals("true",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
    }
    @Test fun factoryWholeValueComparisonIsPreservedForHighAudioFlags() {
        state(ProjectionTransport.CARPLAY_USB,ProjectionPhase.CONNECTED)
        policy.audio(2049);policy.audio(0x1801)
        assertEquals("false",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
    }
    @Test fun androidAutoIgnoresUnrelatedNativeCarplayCallbacks() {
        state(ProjectionTransport.AUTO_WIFI,ProjectionPhase.CONNECTED)
        val before=writes.toList(); policy.nativeConnection(4); policy.audio(2049); policy.playback(1)
        assertEquals(before,writes); assertEquals("2",lastProperty(ProjectionFirmwareStatus.TYPE))
    }
    @Test fun cleanupResetsStatusWithoutSelectingAudioOrChangingSizeInputs() {
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.CONNECTED); policy.call(2); policy.playback(1)
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.STOPPING)
        assertEquals("1",lastProperty(ProjectionFirmwareStatus.TYPE))
        state(ProjectionTransport.NONE,ProjectionPhase.IDLE)
        assertEquals("0",lastProperty(ProjectionFirmwareStatus.TYPE)); assertEquals("false",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
        assertEquals(listOf(0),lastCommand(170)); assertEquals(listOf(-1,3),lastCommand(182))
        assertTrue(writes.filterIsInstance<ProjectionFirmwareWrite.Command>().all { it.command in setOf(170,182) })
        assertTrue(writes.filterIsInstance<ProjectionFirmwareWrite.Property>().all { !it.name.contains("size") })
    }
    @Test fun duplicateStatusCallbacksDoNotFloodToolkit() {
        state(ProjectionTransport.CARPLAY_USB,ProjectionPhase.CONNECTED); policy.call(2); policy.playback(1)
        val before=writes.toList()
        repeat(20) { state(ProjectionTransport.CARPLAY_USB,ProjectionPhase.CONNECTED); policy.call(2); policy.playback(1) }
        assertEquals(before,writes)
    }
    @Test fun failedTeardownDoesNotPretendAnUnreleasedReceiverIsIdle() {
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.CONNECTED)
        policy.call(2); policy.playback(1)
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.STOPPING)
        val before=writes.toList()
        policy.transition(ProjectionState(1,ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.FAILED,
            ProjectionFailure(ProjectionPhase.STOPPING,"Ownership unresolved")))
        assertEquals(before,writes)
        policy.nativeConnection(0)
        assertEquals("0",lastProperty(ProjectionFirmwareStatus.TYPE)); assertEquals(listOf(-1,3),lastCommand(182))
    }
    @Test fun moduleRebindPublishesOnlyLatestStatusesIncludingCleanup() {
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.CONNECTED); policy.call(2); policy.playback(1)
        policy.reset(); writes.clear(); policy.republish()
        assertEquals(listOf(0),lastCommand(170)); assertEquals(listOf(-1,3),lastCommand(182))
        assertEquals("0",lastProperty(ProjectionFirmwareStatus.TYPE)); assertEquals("false",lastProperty(ProjectionFirmwareStatus.CARPLAY_MEDIA))
        assertEquals(4,writes.size)
    }
    @Test fun preparingReceiverDoesNotPublishAnEstablishedProtocol() {
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.PREPARING_RECEIVER)
        assertEquals("0",lastProperty(ProjectionFirmwareStatus.TYPE))
        assertTrue(writes.filterIsInstance<ProjectionFirmwareWrite.Command>().isEmpty())
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.NEGOTIATING)
        assertEquals("1",lastProperty(ProjectionFirmwareStatus.TYPE)); assertEquals(listOf(1,254),lastCommand(182))
    }
    @Test fun nativeProgressSurvivesCoordinatorNegotiatingTransition() {
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.WAITING_FOR_PHONE)
        policy.nativeConnection(1)
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.NEGOTIATING)
        assertEquals(listOf(1,4),lastCommand(182))
        policy.nativeConnection(2); assertEquals(listOf(1,6),lastCommand(182))
        state(ProjectionTransport.CARPLAY_WIFI,ProjectionPhase.NEGOTIATING)
        assertEquals(listOf(1,6),lastCommand(182))
    }
}
