package dev.crown.headunit.projection

import android.media.MediaCodec
import android.media.MediaFormat
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.view.Surface
import java.io.EOFException
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** CC3L video stream: little-endian length followed by an Annex B H.264 access unit. */
class ProjectionVideoReceiver(surface:Surface?,private val viewport:ProjectionViewport,
                             private val event:(String)->Unit,private val socketName:String="/proc/mysocket",
                             private val failed:(Long,String)->Unit={ _,_ -> },
                             private val attempt:()->Long?={ null }):AutoCloseable {
    @Volatile private var outputSurface=surface
    fun setSurface(surface:Surface?) { outputSurface=surface }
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
    private val thread=Thread({receive()},"CrownProjectionVideo")
    fun start() { thread.start() }
    private fun receive() {
        while(running) {
            var codec:MediaCodec?=null
            var codecSurface:Surface?=null
            var generation:Long?=null
            var connectionEpoch=0L
            try {
                val connection=server.accept(); socket=connection
                if(!running)break
                generation=attempt(); connectionEpoch=recovery.connected()
                event("Video socket connected")
                stats.begin(System.nanoTime())
                val input=connection.inputStream
                val info=MediaCodec.BufferInfo()
                var frames=0L
                while(running) {
                    val readStart=System.nanoTime()
                    stats.beforeRead(readStart)
                    val frame=readFrame(input)
                    stats.afterRead(readStart,System.nanoTime(),frame.size)
                    if(generation==null)generation=attempt()
                    val surface=outputSurface?.takeIf { it.isValid }
                    if(surface !== codecSurface) {
                        if(codec!=null)stats.codecStopped()
                        runCatching { codec?.stop() }; runCatching { codec?.release() }
                        codec=null; codecSurface=surface
                    }
                    if(surface==null) { stats.withoutSurface++; continue } // Keep consuming native packets while another app is visible.
                    if(codec==null) {
                        codec=MediaCodec.createDecoderByType("video/avc")
                        codec.configure(MediaFormat.createVideoFormat("video/avc",viewport.width,viewport.height).apply { setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,2097152) },surface,null,0)
                        codec.start()
                        stats.codecStarts++
                    }
                    val waitStart=System.nanoTime()
                    var slot=codec.dequeueInputBuffer(10000)
                    var retries=0
                    while(slot<0 && running && outputSurface===surface && surface.isValid && retries++<25) { drain(codec,info); slot=codec.dequeueInputBuffer(10000) }
                    stats.inputWaited(System.nanoTime()-waitStart,minOf(retries,25),slot>=0)
                    if(!running) break
                    if(outputSurface!==surface || !surface.isValid) {
                        stats.codecStopped()
                        runCatching { codec.stop() }; runCatching { codec.release() }
                        codec=null; codecSurface=null; continue
                    }
                    check(slot>=0) { "CarPlay decoder input timed out" }
                    val buffer=codec.getInputBuffer(slot) ?: error("Missing decoder input")
                    check(frame.size<=buffer.capacity()) { "Video packet exceeds decoder capacity" }
                    buffer.clear(); buffer.put(frame)
                    codec.queueInputBuffer(slot,0,frame.size,frames*1000000/viewport.fps,0)
                    frames++
                    stats.queued++; stats.pending++
                    drain(codec,info)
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
                runCatching { codec?.stop() }; runCatching { codec?.release() }; runCatching { socket?.close() }; socket=null
            }
        }
    }
    private fun drain(codec:MediaCodec,info:MediaCodec.BufferInfo) {
        while(running) {
            val index=codec.dequeueOutputBuffer(info,0)
            if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val format=codec.outputFormat
                fun value(key:String,fallback:Int)=if(format.containsKey(key)) format.getInteger(key) else fallback
                val width=value("crop-right",format.getInteger(MediaFormat.KEY_WIDTH)-1)-value("crop-left",0)+1
                val height=value("crop-bottom",format.getInteger(MediaFormat.KEY_HEIGHT)-1)-value("crop-top",0)+1
                event("Decoder format: $format; visible ${width}x$height")
                stats.formatChanges++
                check(width==viewport.width && height==viewport.height) { "Viewport mismatch: received ${width}x$height, expected ${viewport.width}x${viewport.height}" }
            }
            else if(index>=0) { codec.releaseOutputBuffer(index,true); stats.rendered++; if(stats.pending>0)stats.pending-- }
            else break
        }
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
    }
    /**
     * Ten-second totals for one video socket connection, touched only by the receiver thread.
     * readWait is time blocked in the local socket read, which covers the phone, the wireless link and the
     * native CarPlay process together. handle is the time this thread spent between reads, and inputWait is
     * the part of that spent waiting for a free decoder input buffer (including output draining while waiting).
     */
    private inner class VideoStats {
        var withoutSurface=0L; var codecStarts=0L; var queued=0L; var rendered=0L
        var formatChanges=0L; var failures=0L
        /** Frames queued to the current decoder that have not come out yet. */
        var pending=0L
        private var active=false
        private var windowStart=0L; private var lastReadEnd=0L
        private var packets=0L; private var bytes=0L; private var maxPacket=0
        private var readNs=0L; private var readMaxNs=0L; private var slowReads=0L
        private var handleNs=0L; private var handleMaxNs=0L
        private var inputNs=0L; private var inputMaxNs=0L; private var inputRetries=0L; private var inputNoSlot=0L
        private var codecStops=0L; private var pendingMax=0L
        fun begin(now:Long) { reset(now); lastReadEnd=0L; pending=0L; active=true }
        fun beforeRead(now:Long) {
            if(lastReadEnd!=0L) { val spent=now-lastReadEnd; handleNs+=spent; if(spent>handleMaxNs)handleMaxNs=spent }
            if(pending>pendingMax)pendingMax=pending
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
        fun codecStopped() { codecStops++; pending=0L }
        fun finish(now:Long) { if(active) { active=false; emit(now,"closed") } }
        private fun emit(now:Long,reason:String) {
            fun ms(ns:Long)=ns/1000000
            event("Video stats reason=$reason windowMs=${ms(now-windowStart)} packets=$packets bytes=$bytes maxPacket=$maxPacket"+
                " readWaitMs=${ms(readNs)} readMaxMs=${ms(readMaxNs)} slowReads=$slowReads"+
                " handleMs=${ms(handleNs)} handleMaxMs=${ms(handleMaxNs)}"+
                " inputWaitMs=${ms(inputNs)} inputWaitMaxMs=${ms(inputMaxNs)} inputRetries=$inputRetries inputNoSlot=$inputNoSlot"+
                " queued=$queued rendered=$rendered pending=$pending pendingMax=$pendingMax withoutSurface=$withoutSurface"+
                " codecStarts=$codecStarts codecStops=$codecStops formatChanges=$formatChanges failures=$failures")
            reset(now)
        }
        private fun reset(now:Long) {
            windowStart=now
            packets=0L; bytes=0L; maxPacket=0; readNs=0L; readMaxNs=0L; slowReads=0L
            handleNs=0L; handleMaxNs=0L; inputNs=0L; inputMaxNs=0L; inputRetries=0L; inputNoSlot=0L
            withoutSurface=0L; codecStarts=0L; codecStops=0L; queued=0L; rendered=0L
            formatChanges=0L; failures=0L; pendingMax=pending
        }
    }
    private val stats=VideoStats()
    companion object {
        private const val WINDOW_NS=10_000_000_000L
        private const val SLOW_READ_NS=100_000_000L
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
