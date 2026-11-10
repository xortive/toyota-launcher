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
        assertEquals(listOf(50L,150L,350L),s.jobs.map {it.first})
        s.jobs.toList().forEach {it.second()};s.drain();assertEquals(1,s.dismisses)
        s.reported=true;s.lane.show();s.drain();s.jobs.toList().forEach {it.second()};s.drain()
        assertEquals(5,s.dismisses);assertEquals(3,s.jobs.size)
    }
}
