package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException

class ProjectionProtocolTest {
    @Test fun viewportUsesBothPixelPairsAndRoundedPhysicalAspectRatio() {
        assertEquals(0xda02,ProjectionProtocol.transaction(218))
        assertEquals(0xd702,ProjectionProtocol.transaction(215))
        assertArrayEquals(intArrayOf(0,0,1280,632,1280,632,221,109,0,1399222387,60),ProjectionViewport().arguments())
        assertThrows(IllegalArgumentException::class.java) { ProjectionViewport(height=545) }
    }
    @Test fun readsLittleEndianPacketsAcrossPartialReads() {
        val data=byteArrayOf(5,0,0,0,0,0,0,1,0x67)
        val input=object:ByteArrayInputStream(data) {
            override fun read(b:ByteArray,off:Int,len:Int)=super.read(b,off,minOf(len,2))
        }
        assertArrayEquals(byteArrayOf(0,0,0,1,0x67),ProjectionVideoReceiver.readFrame(input))
    }
    @Test fun rejectsOversizedOrTruncatedPackets() {
        assertThrows(IllegalArgumentException::class.java) { ProjectionVideoReceiver.readFrame(ByteArrayInputStream(byteArrayOf(-1,-1,-1,127))) }
        assertThrows(EOFException::class.java) { ProjectionVideoReceiver.readFrame(ByteArrayInputStream(byteArrayOf(5,0,0,0,0))) }
    }
}
