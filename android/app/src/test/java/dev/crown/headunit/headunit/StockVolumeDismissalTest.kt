package dev.crown.headunit.headunit

import org.junit.Assert.*
import org.junit.Test

class StockVolumeDismissalTest {
    private class Scene {
        var owned=true;var reported=true;var window=false;var dismisses=0
        val jobs=mutableListOf<Pair<Long,()->Unit>>()
        val sends=mutableListOf<()->Boolean>()
        val lane=StockVolumeDismissal({ delay,job->jobs.add(delay to job) },{jobs.clear()},
            {owned},{reported},{guard->sends.add(guard)})
        fun drain() { sends.toList().forEach { if(it()) { dismisses++;window=false } };sends.clear() }
    }
    @Test fun callbackBeforeWindowStillDismissesAfterTheWindowAppears() {
        val s=Scene();s.lane.show();s.drain();assertFalse(s.window)
        // MS publishes 25=1, then its UI creates the window after the initial hide.
        s.window=true;s.jobs.first().second();s.drain();assertFalse(s.window);assertEquals(2,s.dismisses)
        s.reported=false;s.jobs.drop(1).forEach { it.second() };s.drain();assertEquals(2,s.dismisses)
    }
    @Test fun disableOrReplacementRetiresAlreadyQueuedToolkitCommands() {
        val s=Scene();s.lane.show();val stale=s.jobs.map {it.second}
        s.owned=false;s.drain();stale.forEach {it()};s.drain();assertEquals(0,s.dismisses)
        s.owned=true;s.lane.show();s.lane.cancel();s.drain();assertEquals(0,s.dismisses)
        s.lane.show();stale.forEach {it()};assertEquals(1,s.sends.size)
        s.drain();assertEquals(1,s.dismisses)
    }
    @Test fun retriesAreBoundedAndRequireAReportedStockWindow() {
        val s=Scene();s.reported=false;s.lane.show();s.drain()
        assertEquals(StockVolumeDismissal.RETRIES,s.jobs.map {it.first})
        s.jobs.toList().forEach {it.second()};s.drain();assertEquals(1,s.dismisses)
        s.reported=true;s.lane.show();s.drain();s.jobs.toList().forEach {it.second()};s.drain()
        val retries=StockVolumeDismissal.RETRIES.size
        assertEquals(2+retries,s.dismisses);assertEquals(retries,s.jobs.size)
    }
    @Test fun retriesRunEveryFrameForTheFirst150MsThenTaperBy400Ms() {
        val s=Scene();s.lane.show()
        val delays=s.jobs.map {it.first}
        assertEquals(delays.sorted(),delays)
        val dense=delays.filter { it<=150 }
        assertTrue(dense.first()<=20);assertTrue(dense.last()>=140)
        assertTrue(dense.zipWithNext().all { (a,b) -> b-a<=20 })
        assertTrue(delays.last() in 350L..400L);assertTrue(delays.size<=12)
    }
    @Test fun stockWindowDroppingEndsTheDenseRetries() {
        val s=Scene();s.lane.show();s.drain()
        s.window=true;s.jobs.take(2).forEach { it.second() };s.drain();assertEquals(3,s.dismisses)
        s.reported=false;s.jobs.drop(2).forEach { it.second() };s.drain();assertEquals(3,s.dismisses)
    }
}
