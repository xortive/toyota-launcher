package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test

class TeardownJoinTest {
    private class Rig {
        val events=mutableListOf<String>()
        var finishHotspot:((Boolean)->Unit)?=null
        val join=TeardownJoin({ done -> events.add("hotspot"); finishHotspot=done }) { clean -> events.add("completed clean=$clean") }
    }
    @Test fun hotspotWaitsForBothReceiversAndCompletesOnce() {
        val r=Rig()
        r.join.nativeStopped(true)
        assertEquals(emptyList<String>(),r.events)
        r.join.autoStopped(true)
        assertEquals(listOf("hotspot"),r.events)
        r.finishHotspot!!(true)
        r.finishHotspot!!(true)
        assertEquals(listOf("hotspot","completed clean=true"),r.events)
    }
    @Test fun anyUncleanPartMakesTheTeardownUnclean() {
        val r=Rig()
        r.join.autoStopped(true); r.join.nativeStopped(false)
        r.finishHotspot!!(true)
        assertEquals(listOf("hotspot","completed clean=false"),r.events)
    }
    @Test fun synchronousHotspotStopStillCompletesOnce() {
        val events=mutableListOf<String>()
        val join=TeardownJoin({ done -> events.add("hotspot"); done(false) }) { clean -> events.add("completed clean=$clean") }
        join.autoStopped(true); join.nativeStopped(true)
        assertEquals(listOf("hotspot","completed clean=false"),events)
    }
}
