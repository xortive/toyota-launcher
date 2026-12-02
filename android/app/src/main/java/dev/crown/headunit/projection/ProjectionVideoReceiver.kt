package dev.crown.headunit.projection

import android.media.MediaCodec
import android.media.MediaFormat
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.io.EOFException
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * CC3L video stream: little-endian length followed by an Annex B H.264 access unit.
 * The receive thread reads packets and owns decoder creation and teardown. The decoder runs in callback mode and
 * every decoded frame is presented as soon as it is produced, so a frame never waits for the next packet to arrive.
 */
class ProjectionVideoReceiver(surface:Surface?,private val viewport:ProjectionViewport,
                             private val event:(String)->Unit,private val socketName:String="/proc/mysocket",
                             private val failed:(Long,String)->Unit={ _,_ -> },
                             private val attempt:()->Long?={ null },
                             private val refresh:()->Unit={}):AutoCloseable {
    @Volatile private var outputSurface=surface
    /** Bumped when the view creates its surface again. Android 10 reuses the same Surface object for the new buffer queue. */
    @Volatile private var surfaceGeneration=0L
    /** Operating-rate hint for decoders created from now on. */
    @Volatile var frameRate=viewport.fps
    /**
     * Callbacks render only to the current surface. When a surface goes away, the barrier waits for an in-flight callback,
     * so once this returns (for example from surfaceDestroyed) no frame is queued to it; its decoder is retired on the next packet.
     * [replaced] marks a surface the view has just created, even when it is the same object as before.
     */
    fun setSurface(surface:Surface?,replaced:Boolean=false) {
        val previous=outputSurface
        if(replaced)surfaceGeneration++
        outputSurface=surface
        if(previous==null || (previous===surface && !replaced))return
        if(!callbackThread.isAlive || Thread.currentThread()===callbackThread)return
        val done=java.util.concurrent.CountDownLatch(1)
        if(callbacks.post { done.countDown() })runCatching { done.await(200,TimeUnit.MILLISECONDS) }
    }
    private val server=LocalServerSocket(socketName)
    @Volatile private var running=true
    @Volatile private var socket:LocalSocket?=null
    private val deadlines=Executors.newSingleThreadScheduledExecutor()
    private var lossDeadline:ScheduledFuture<*>?=null
    private val recovery:CarplayVideoRecovery=CarplayVideoRecovery({ epoch,delay ->
        lossDeadline?.cancel(false)
        lossDeadline=deadlines.schedule({ recoveryTimeout(epoch) },delay,TimeUnit.MILLISECONDS)
    },{ lossDeadline?.cancel(false); lossDeadline=null },failed)
    private fun recoveryTimeout(epoch:Long)=recovery.timeout(epoch)
    /** Decoder callbacks run here at display priority; finished frames are presented from the output callback. */
    private val callbackThread=HandlerThread("CrownProjectionRender",android.os.Process.THREAD_PRIORITY_DISPLAY)
    private lateinit var callbacks:Handler
    /** A decoder error or size mismatch reported by a callback, rethrown on the receive thread. */
    @Volatile private var renderFailure:Exception?=null
    private val thread=Thread({receive()},"CrownProjectionVideo")
    fun start() { callbackThread.start(); callbacks=Handler(callbackThread.looper); thread.start() }
    private fun receive() {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY) }
        while(running) {
            var decoder:Decoder?=null
            var generation:Long?=null
            var connectionEpoch=0L
            val failures=ArrayDeque<Long>()
            fun retire() { decoder?.let { it.retire(); stats.codecStopped() }; decoder=null; renderFailure=null }
            /** A fresh decoder usually recovers; repeated failures in a short window fail the session. */
            fun decoderFailed(e:Exception) {
                val now=System.nanoTime()
                failures.addLast(now); while(failures.isNotEmpty() && now-failures.first()>DECODER_FAILURE_WINDOW_NS)failures.removeFirst()
                event("Video decoder failure ${failures.size}/$DECODER_FAILURE_LIMIT (${e.javaClass.simpleName})")
                retire()
                if(failures.size>=DECODER_FAILURE_LIMIT)throw e
                refresh()
            }
            try {
                val connection=server.accept(); socket=connection
                if(!running)break
                generation=attempt(); connectionEpoch=recovery.connected()
                renderFailure=null
                event("Video socket connected")
                stats.begin(System.nanoTime())
                val input=connection.inputStream
                var frames=0L
                while(running) {
                    val readStart=System.nanoTime()
                    stats.beforeRead(readStart)
                    val frame=readFrame(input)
                    val arrived=System.nanoTime()
                    stats.afterRead(readStart,arrived,frame.size)
                    if(generation==null)generation=attempt()
                    val surface=outputSurface?.takeIf { it.isValid }
                    val surfaceEpoch=surfaceGeneration
                    // A failure from a decoder whose surface went away belongs to that decoder, not the session.
                    decoder?.let { if(!it.matches(surface,surfaceEpoch))retire() }
                    renderFailure?.let { failure -> decoderFailed(failure) }
                    if(surface==null) { stats.withoutSurface++; continue } // Keep consuming native packets while another app is visible.
                    try {
                        val active=decoder ?: run { stats.decoderStarted(); Decoder(surface,surfaceEpoch).also { decoder=it; stats.codecStarts++ } }
                        val waitStart=System.nanoTime()
                        var slot=active.freeInputs.poll(INPUT_WAIT_MS,TimeUnit.MILLISECONDS)
                        var retries=0
                        while(slot==null && running && renderFailure==null && active.matches(outputSurface,surfaceGeneration) && surface.isValid && retries++<25)
                            slot=active.freeInputs.poll(INPUT_WAIT_MS,TimeUnit.MILLISECONDS)
                        stats.inputWaited(System.nanoTime()-waitStart,minOf(retries,25),slot!=null)
                        if(!running) break
                        if(!active.matches(outputSurface,surfaceGeneration) || !surface.isValid) { retire(); continue }
                        renderFailure?.let { throw it }
                        checkNotNull(slot) { "CarPlay decoder input timed out" }
                        val buffer=active.codec.getInputBuffer(slot) ?: error("Missing decoder input")
                        check(frame.size<=buffer.capacity()) { "Video packet exceeds decoder capacity" }
                        buffer.clear(); buffer.put(frame)
                        active.codec.queueInputBuffer(slot,0,frame.size,arrived/1000,0)
                    } catch(e:IllegalStateException) { decoderFailed(e); continue }
                    catch(e:IllegalArgumentException) { decoderFailed(e); continue }
                    frames++
                    stats.queued()
                    if(frames==1L || frames%100==0L) event("Video packets: $frames")
                }
            } catch(e:Exception) { if(running) {
                stats.failures++
                event("Video receiver failure (${e.javaClass.simpleName})")
                if(e is IllegalStateException || e is IllegalArgumentException)generation?.let {
                    failed(it,"CarPlay video configuration or decoding failed (${e.javaClass.simpleName})")
                }
                else recovery.lost(connectionEpoch,generation,"CarPlay video socket was lost (${e.javaClass.simpleName})")
            } }
            finally {
                stats.finish(System.nanoTime())
                decoder?.retire(); runCatching { socket?.close() }; socket=null
            }
        }
    }
    /**
     * One running decoder in callback mode. Free input buffers queue up for the receive thread; finished frames are
     * presented immediately on the callback thread. MediaCodec.stop() discards queued callbacks, and the retired flag
     * covers one already running.
     */
    private inner class Decoder(private val target:Surface,private val surfaceEpoch:Long) {
        val codec:MediaCodec=MediaCodec.createDecoderByType("video/avc")
        val freeInputs=LinkedBlockingQueue<Int>()
        @Volatile private var retired=false
        fun matches(surface:Surface?,epoch:Long)=surface===target && epoch==surfaceEpoch
        /** True while this decoder's surface is the receiver's current surface. Other frames are dropped and errors ignored. */
        private val current get()=!retired && matches(outputSurface,surfaceGeneration)
        init {
            codec.setCallback(object:MediaCodec.Callback() {
                override fun onInputBufferAvailable(c:MediaCodec,index:Int) { if(!retired)freeInputs.offer(index) }
                override fun onOutputBufferAvailable(c:MediaCodec,index:Int,info:MediaCodec.BufferInfo) {
                    // Present now; if several frames finish within one display refresh, the display keeps the newest.
                    guarded { if(current) { c.releaseOutputBuffer(index,System.nanoTime()); stats.rendered() } else c.releaseOutputBuffer(index,false) }
                }
                override fun onOutputFormatChanged(c:MediaCodec,format:MediaFormat) { guarded { checkFormat(format) } }
                override fun onError(c:MediaCodec,e:MediaCodec.CodecException) { if(current)renderFailure=e }
            },callbacks)
            try {
                codec.configure(MediaFormat.createVideoFormat("video/avc",viewport.width,viewport.height).apply {
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,2097152)
                    // Real-time priority and an operating rate at the projection frame rate keep the decoder from idling clocks down.
                    setInteger(MediaFormat.KEY_PRIORITY,0)
                    setInteger(MediaFormat.KEY_OPERATING_RATE,frameRate)
                },target,null,0)
                codec.start()
            } catch(e:Exception) { retired=true; codec.release(); throw e }
        }
        private inline fun guarded(block:()->Unit) {
            if(retired)return
            try { block() } catch(e:IllegalStateException) { if(current)renderFailure=e }
        }
        fun retire() { retired=true; runCatching { codec.stop() }; runCatching { codec.release() } }
    }
    private fun checkFormat(format:MediaFormat) {
        fun value(key:String,fallback:Int)=if(format.containsKey(key)) format.getInteger(key) else fallback
        val width=value("crop-right",format.getInteger(MediaFormat.KEY_WIDTH)-1)-value("crop-left",0)+1
        val height=value("crop-bottom",format.getInteger(MediaFormat.KEY_HEIGHT)-1)-value("crop-top",0)+1
        event("Decoder format: $format; visible ${width}x$height")
        stats.formatChanged()
        check(width==viewport.width && height==viewport.height) { "Viewport mismatch: received ${width}x$height, expected ${viewport.width}x${viewport.height}" }
    }
    override fun close() {
        running=false
        recovery.close(); deadlines.shutdownNow()
        runCatching { socket?.close() }
        // Closing a listening fd does not wake another thread blocked in accept on this kernel.
        // Wake that accept before closing, so the abstract address can be rebound on reconnect.
        if(thread.isAlive && socket==null)runCatching {
            LocalSocket().use { it.connect(LocalSocketAddress(socketName,LocalSocketAddress.Namespace.ABSTRACT)) }
        }
        runCatching { server.close() }; thread.interrupt()
        if(Thread.currentThread()!==thread && thread.isAlive)runCatching { thread.join(500) }
        callbackThread.quitSafely()
    }
    /**
     * Ten-second totals for one video socket connection. The receive thread owns every field except the rendered and
     * format-change counters, which decoder callbacks increment.
     * readWait is time blocked in the local socket read, which covers the phone, the wireless link and the
     * native CarPlay process together. handle is the time the receive thread spent between reads, and inputWait is
     * the part of that spent waiting for a free decoder input buffer.
     */
    private inner class VideoStats {
        var withoutSurface=0L; var codecStarts=0L; var failures=0L
        private var queued=0L
        private val rendered=AtomicLong(); private val formatChanges=AtomicLong()
        private var renderedMark=0L; private var formatMark=0L
        /** Frames queued to the current decoder, and how many of those the callbacks have presented. */
        private var decoderQueued=0L; private val decoderRendered=AtomicLong()
        private val pending get()=decoderQueued-decoderRendered.get()
        private var active=false
        private var windowStart=0L; private var lastReadEnd=0L
        private var packets=0L; private var bytes=0L; private var maxPacket=0
        private var readNs=0L; private var readMaxNs=0L; private var slowReads=0L
        private var handleNs=0L; private var handleMaxNs=0L
        private var inputNs=0L; private var inputMaxNs=0L; private var inputRetries=0L; private var inputNoSlot=0L
        private var codecStops=0L; private var pendingMax=0L
        fun begin(now:Long) { decoderStarted(); reset(now); lastReadEnd=0L; active=true }
        fun beforeRead(now:Long) {
            if(lastReadEnd!=0L) { val spent=now-lastReadEnd; handleNs+=spent; if(spent>handleMaxNs)handleMaxNs=spent }
            val waiting=pending; if(waiting>pendingMax)pendingMax=waiting
            if(now-windowStart>=WINDOW_NS)emit(now,"interval")
        }
        fun afterRead(start:Long,now:Long,size:Int) {
            val spent=now-start
            packets++; bytes+=size+4; if(size>maxPacket)maxPacket=size
            readNs+=spent; if(spent>readMaxNs)readMaxNs=spent; if(spent>=SLOW_READ_NS)slowReads++
            lastReadEnd=now
        }
        fun inputWaited(spent:Long,retries:Int,gotSlot:Boolean) {
            inputNs+=spent; if(spent>inputMaxNs)inputMaxNs=spent
            inputRetries+=retries; if(!gotSlot)inputNoSlot++
        }
        fun queued() { queued++; decoderQueued++ }
        /** Decoder callback thread. */
        fun rendered() { rendered.incrementAndGet(); decoderRendered.incrementAndGet() }
        /** Decoder callback thread. */
        fun formatChanged() { formatChanges.incrementAndGet() }
        fun decoderStarted() { decoderQueued=0L; decoderRendered.set(0L) }
        fun codecStopped() { codecStops++; decoderStarted() }
        fun finish(now:Long) { if(active) { active=false; emit(now,"closed") } }
        private fun emit(now:Long,reason:String) {
            fun ms(ns:Long)=ns/1000000
            event("Video stats reason=$reason windowMs=${ms(now-windowStart)} packets=$packets bytes=$bytes maxPacket=$maxPacket"+
                " readWaitMs=${ms(readNs)} readMaxMs=${ms(readMaxNs)} slowReads=$slowReads"+
                " handleMs=${ms(handleNs)} handleMaxMs=${ms(handleMaxNs)}"+
                " inputWaitMs=${ms(inputNs)} inputWaitMaxMs=${ms(inputMaxNs)} inputRetries=$inputRetries inputNoSlot=$inputNoSlot"+
                " queued=$queued rendered=${rendered.get()-renderedMark} pending=$pending pendingMax=$pendingMax withoutSurface=$withoutSurface"+
                " codecStarts=$codecStarts codecStops=$codecStops formatChanges=${formatChanges.get()-formatMark} failures=$failures")
            reset(now)
        }
        private fun reset(now:Long) {
            windowStart=now
            packets=0L; bytes=0L; maxPacket=0; readNs=0L; readMaxNs=0L; slowReads=0L
            handleNs=0L; handleMaxNs=0L; inputNs=0L; inputMaxNs=0L; inputRetries=0L; inputNoSlot=0L
            withoutSurface=0L; codecStarts=0L; codecStops=0L; queued=0L
            renderedMark=rendered.get(); formatMark=formatChanges.get()
            failures=0L; pendingMax=pending
        }
    }
    private val stats=VideoStats()
    companion object {
        private const val WINDOW_NS=10_000_000_000L
        private const val SLOW_READ_NS=100_000_000L
        /** One wait for a free decoder input buffer; the receive thread retries up to 25 times. */
        private const val INPUT_WAIT_MS=10L
        /** Decoder failures tolerated within the window before the session is failed. */
        private const val DECODER_FAILURE_LIMIT=3
        private const val DECODER_FAILURE_WINDOW_NS=10_000_000_000L
        fun readFrame(input:InputStream):ByteArray {
            val header=ByteArray(4); readExactly(input,header)
            val length=(header[0].toInt() and 255) or ((header[1].toInt() and 255) shl 8) or
                ((header[2].toInt() and 255) shl 16) or ((header[3].toInt() and 255) shl 24)
            require(length in 5..2097152) { "Unexpected video packet length $length" }
            val frame=ByteArray(length); readExactly(input,frame)
            require(frame[0]==0.toByte() && frame[1]==0.toByte() && frame[2]==0.toByte() && frame[3]==1.toByte()) { "Missing H.264 start code" }
            return frame
        }
        private fun readExactly(input:InputStream,bytes:ByteArray) {
            var offset=0
            while(offset<bytes.size) {
                val count=input.read(bytes,offset,bytes.size-offset)
                if(count<0) throw EOFException("Video socket closed")
                if(count>0) offset+=count
            }
        }
    }
}
