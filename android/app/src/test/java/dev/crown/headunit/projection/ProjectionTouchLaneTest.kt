package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ProjectionTouchLaneTest {
    @Test fun touchesArriveInOrderAndNothingIsSentAfterClose() {
        val sent=java.util.Collections.synchronizedList(mutableListOf<ProjectionTouch>())
        val gate=CountDownLatch(1); val released=CountDownLatch(1)
        val lane=ProjectionTouchLane { touch -> if(sent.isEmpty()) { gate.countDown(); released.await(5,TimeUnit.SECONDS) }; sent.add(touch) }
        lane.offer(ProjectionTouch(0,0,TouchPhase.PRESS))
        assertTrue(gate.await(5,TimeUnit.SECONDS))
        // Queued behind a slow call: the drags merge, the release stays after them.
        lane.offer(ProjectionTouch(1,1,TouchPhase.DRAG)); lane.offer(ProjectionTouch(2,2,TouchPhase.DRAG)); lane.offer(ProjectionTouch(2,2,TouchPhase.RELEASE))
        released.countDown()
        val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5)
        while(sent.size<3 && System.nanoTime()<deadline)Thread.sleep(5)
        assertEquals(listOf(ProjectionTouch(0,0,TouchPhase.PRESS),ProjectionTouch(2,2,TouchPhase.DRAG),ProjectionTouch(2,2,TouchPhase.RELEASE)),sent.toList())
        lane.close()
        lane.offer(ProjectionTouch(5,5,TouchPhase.PRESS))
        Thread.sleep(50)
        assertEquals(3,sent.size)
    }
}
