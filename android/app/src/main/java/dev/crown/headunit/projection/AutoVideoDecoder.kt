package dev.crown.headunit.projection

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface

/** Bounded callback queue. Every frame is acknowledged once, even when hidden, failed or closing. */
class AutoVideoDecoder(private val event:(String)->Unit,
    private val failed:(String)->Unit={},private val firstRendered:()->Unit={}):AutoCloseable {
    private val thread=HandlerThread("ToyotaAutoVideo").apply { start() }
    private val handler=Handler(thread.looper)
    @Volatile private var alive=true
    @Volatile private var requestedSurface:Surface?=null
    private val pipeline=AutoVideoPipeline(::create,{ message -> event(message); failed(message) },{
        event("Android Auto first video frame rendered"); firstRendered()
    })
    private val frames=AutoVideoFrames({ alive },{ handler.post(it) },{ bytes,timestamp ->
        pipeline.frame(bytes,timestamp); watchRendering()
    },{ failure -> failed("Android Auto video frame handling failed (${receiverRootCause(failure).javaClass.simpleName})") })
    private var watchedEpoch=-1L
    private var renderDeadline:Runnable?=null
    private val drainPending=object:Runnable {
        override fun run() {
            if(!alive)return
            pipeline.drain(); watchRendering()
            if(pipeline.decoding)handler.postDelayed(this,10)
        }
    }
    fun surface(value:Surface?) {
        requestedSurface=value
        if(alive)handler.post {
            if(!alive || requestedSurface!==value)return@post
            pipeline.surface(value?.takeIf { it.isValid }); scheduleDrain(); watchRendering()
        }
    }
    fun size(w:Int,h:Int) { if(alive)handler.post { if(alive) { pipeline.size(w,h); scheduleDrain(); watchRendering() } } }
    fun configuration(bytes:ByteArray) {
        val copy=bytes.copyOf()
        if(alive)handler.post { if(alive) { pipeline.configuration(copy); watchRendering() } }
    }
    fun frame(bytes:ByteArray,timestamp:Long,ack:()->Unit) {
        frames.submit(bytes,timestamp,ack)
    }
    private fun scheduleDrain() {
        handler.removeCallbacks(drainPending)
        if(pipeline.decoding)handler.post(drainPending)
    }
    private fun watchRendering() {
        if(!pipeline.awaitingRender) {
            renderDeadline?.let(handler::removeCallbacks); renderDeadline=null; watchedEpoch=-1
        } else if(watchedEpoch!=pipeline.epoch) {
            renderDeadline?.let(handler::removeCallbacks)
            val epoch=pipeline.epoch; watchedEpoch=epoch
            val surface=requestedSurface
            renderDeadline=Runnable {
                if(alive && requestedSurface===surface && surface?.isValid==true)pipeline.renderTimeout(epoch)
            }.also { handler.postDelayed(it,8000) }
        }
    }
    private fun create(output:Any,width:Int,height:Int,rendered:()->Unit):AutoVideoCodec {
        val surface=output as Surface
        val codec=MediaCodec.createDecoderByType("video/avc")
        try {
            codec.configure(MediaFormat.createVideoFormat("video/avc",width,height).apply {
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,2097152)
            },surface,null,0)
            codec.setOnFrameRenderedListener({ _,_,_ ->
                if(alive && requestedSurface===surface && surface.isValid)rendered()
            },handler)
            codec.start()
        } catch(failure:Exception) { runCatching { codec.release() }; throw failure }
        return object:AutoVideoCodec {
            private fun current()=alive && requestedSurface===surface && surface.isValid
            override fun submit(bytes:ByteArray,timestamp:Long) {
                if(!current())return
                drain()
                var slot=codec.dequeueInputBuffer(10000); var attempts=0
                while(slot<0 && current() && attempts++<25) { drain(); slot=codec.dequeueInputBuffer(10000) }
                if(!current())return
                check(slot>=0) { "Decoder input timed out" }
                val buffer=codec.getInputBuffer(slot) ?: error("Missing decoder input")
                require(bytes.size<=buffer.capacity()); buffer.clear(); buffer.put(bytes)
                codec.queueInputBuffer(slot,0,bytes.size,timestamp,0); drain()
            }
            override fun drain() {
                if(!current())return
                val info=MediaCodec.BufferInfo()
                while(current()) {
                    val index=codec.dequeueOutputBuffer(info,0)
                    if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED)event("Android Auto decoder format: ${codec.outputFormat}")
                    else if(index>=0)codec.releaseOutputBuffer(index,true)
                    else break
                }
            }
            override fun close() { runCatching { codec.stop() }; codec.release() }
        }
    }
    override fun close() {
        if(!alive)return
        alive=false; requestedSurface=null
        handler.post {
            handler.removeCallbacks(drainPending); renderDeadline?.let(handler::removeCallbacks)
            pipeline.close(); thread.quitSafely()
        }
    }
}
