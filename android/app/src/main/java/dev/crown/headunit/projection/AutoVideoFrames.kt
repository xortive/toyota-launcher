package dev.crown.headunit.projection

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Bounded outstanding work; each native frame credit returns exactly once on every exit path. */
class AutoVideoFrames(private val active:()->Boolean,private val post:(()->Unit)->Boolean,
    private val consume:(ByteArray,Long)->Unit,private val failed:(Exception)->Unit,
    private val limit:Int=16) {
    private val pending=AtomicInteger()
    val outstanding get()=pending.get()
    fun submit(bytes:ByteArray,timestamp:Long,ack:()->Unit) {
        val done=AtomicBoolean()
        var counted=false
        fun complete() {
            if(done.compareAndSet(false,true)) {
                if(counted)pending.decrementAndGet()
                try { ack() } catch(failure:Exception) { failed(failure) }
            }
        }
        if(!active()) { complete(); return }
        counted=true
        if(pending.incrementAndGet()>limit) { complete(); return }
        try {
            if(!post {
                if(done.get())return@post
                try { if(active())consume(bytes,timestamp) }
                catch(failure:Exception) { failed(failure) }
                finally { complete() }
            })complete()
        } catch(failure:Exception) { complete(); failed(failure) }
    }
}
