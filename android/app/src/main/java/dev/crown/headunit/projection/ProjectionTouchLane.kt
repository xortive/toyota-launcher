package dev.crown.headunit.projection

import java.util.concurrent.locks.ReentrantLock

enum class TouchPhase { PRESS, DRAG, RELEASE }
data class ProjectionTouch(val x:Int,val y:Int,val phase:TouchPhase)

/** Pending touches in order. A drag that queues behind another drag replaces it, so only the newest position is sent. */
class ProjectionTouchQueue {
    private val pending=ArrayDeque<ProjectionTouch>()
    fun offer(touch:ProjectionTouch) {
        if(touch.phase==TouchPhase.DRAG && pending.lastOrNull()?.phase==TouchPhase.DRAG)pending.removeLast()
        pending.addLast(touch)
    }
    fun poll():ProjectionTouch?=pending.removeFirstOrNull()
    fun isEmpty()=pending.isEmpty()
    fun clear()=pending.clear()
}

/** Sends CarPlay touches on a dedicated display-priority thread, independent of the receiver command lane. */
class ProjectionTouchLane(private val send:(ProjectionTouch)->Unit):AutoCloseable {
    private val lock=ReentrantLock()
    private val available=lock.newCondition()
    private val queue=ProjectionTouchQueue()
    private var open=true
    private val thread=Thread({ run() },"CrownProjectionTouch").also { it.start() }
    fun offer(touch:ProjectionTouch) {
        lock.lock()
        try { if(open) { queue.offer(touch); available.signal() } } finally { lock.unlock() }
    }
    private fun next():ProjectionTouch? {
        lock.lock()
        try {
            while(open && queue.isEmpty())available.await()
            return if(open)queue.poll() else null
        } finally { lock.unlock() }
    }
    private fun run() {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY) }
        try { while(true)send(next() ?: return) } catch(_:InterruptedException) { }
    }
    override fun close() {
        lock.lock()
        try { open=false; queue.clear(); available.signalAll() } finally { lock.unlock() }
    }
}
