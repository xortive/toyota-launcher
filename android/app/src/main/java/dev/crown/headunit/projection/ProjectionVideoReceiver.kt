package dev.crown.headunit.projection

import android.media.MediaCodec
import android.media.MediaFormat
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.view.Surface
import java.io.EOFException
import java.io.InputStream

/** CC3L video stream: little-endian length followed by an Annex B H.264 access unit. */
class ProjectionVideoReceiver(surface:Surface?,private val viewport:ProjectionViewport,
                              private val event:(String)->Unit):AutoCloseable {
    @Volatile private var outputSurface=surface
    fun setSurface(surface:Surface?) { outputSurface=surface }
    private val server=LocalServerSocket("/proc/mysocket")
    @Volatile private var running=true
    @Volatile private var socket:LocalSocket?=null
    private val thread=Thread({receive()},"CrownProjectionVideo")
    fun start() { thread.start() }
    private fun receive() {
        while(running) {
            var codec:MediaCodec?=null
            var codecSurface:Surface?=null
            try {
                val connection=server.accept(); socket=connection
                event("Video socket connected")
                val input=connection.inputStream
                val info=MediaCodec.BufferInfo()
                var frames=0L
                while(running) {
                    val frame=readFrame(input)
                    val surface=outputSurface?.takeIf { it.isValid }
                    if(surface !== codecSurface) {
                        runCatching { codec?.stop() }; runCatching { codec?.release() }
                        codec=null; codecSurface=surface
                    }
                    if(surface==null) continue // Keep consuming native packets while another app is visible.
                    if(codec==null) {
                        codec=MediaCodec.createDecoderByType("video/avc")
                        codec.configure(MediaFormat.createVideoFormat("video/avc",viewport.width,viewport.height).apply { setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,2097152) },surface,null,0)
                        codec.start()
                    }
                    var slot=codec.dequeueInputBuffer(10000)
                    while(slot<0 && running) { drain(codec,info); slot=codec.dequeueInputBuffer(10000) }
                    if(!running) break
                    val buffer=codec.getInputBuffer(slot) ?: error("Missing decoder input")
                    check(frame.size<=buffer.capacity()) { "Video packet exceeds decoder capacity" }
                    buffer.clear(); buffer.put(frame)
                    codec.queueInputBuffer(slot,0,frame.size,frames*1000000/viewport.fps,0)
                    frames++
                    drain(codec,info)
                    if(frames==1L || frames%100==0L) event("Video packets: $frames")
                }
            } catch(e:Exception) { if(running) event("Video receiver: ${e.message}") }
            finally { runCatching { codec?.stop() }; runCatching { codec?.release() }; runCatching { socket?.close() }; socket=null }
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
                check(width==viewport.width && height==viewport.height) { "Viewport mismatch: received ${width}x$height, expected ${viewport.width}x${viewport.height}" }
            }
            else if(index>=0) codec.releaseOutputBuffer(index,true)
            else break
        }
    }
    override fun close() {
        running=false; runCatching { socket?.close() }; runCatching { server.close() }; thread.interrupt()
    }
    companion object {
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
