package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test
class ProjectionTouchQueueTest {
    private fun drain(queue:ProjectionTouchQueue)=generateSequence { queue.poll() }.toList()
    @Test fun queuedDragsCollapseToNewestWithoutCrossingPressOrRelease() {
        val queue=ProjectionTouchQueue()
        listOf(ProjectionTouch(1,1,TouchPhase.PRESS),ProjectionTouch(2,2,TouchPhase.DRAG),ProjectionTouch(3,3,TouchPhase.DRAG),
            ProjectionTouch(3,3,TouchPhase.RELEASE),ProjectionTouch(9,9,TouchPhase.PRESS),ProjectionTouch(8,8,TouchPhase.DRAG),
            ProjectionTouch(7,7,TouchPhase.DRAG)).forEach(queue::offer)
        assertEquals(listOf(ProjectionTouch(1,1,TouchPhase.PRESS),ProjectionTouch(3,3,TouchPhase.DRAG),ProjectionTouch(3,3,TouchPhase.RELEASE),
            ProjectionTouch(9,9,TouchPhase.PRESS),ProjectionTouch(7,7,TouchPhase.DRAG)),drain(queue))
    }
    @Test fun dragAfterSentDragIsKept() {
        val queue=ProjectionTouchQueue()
        queue.offer(ProjectionTouch(1,1,TouchPhase.DRAG)); assertEquals(TouchPhase.DRAG,queue.poll()?.phase)
        queue.offer(ProjectionTouch(2,2,TouchPhase.DRAG)); assertEquals(ProjectionTouch(2,2,TouchPhase.DRAG),queue.poll())
    }
}
