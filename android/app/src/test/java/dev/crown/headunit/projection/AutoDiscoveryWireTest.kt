package dev.crown.headunit.projection
import org.junit.Assert.*
import org.junit.Test

class AutoDiscoveryWireTest {
    @Test fun fragmentedAndCoalescedFrames() {
        val got=mutableListOf<AutoDiscoveryWire.Message>()
        val buffer=AutoDiscoveryBuffer { got.add(it) }
        val bytes=AutoDiscoveryWire.frame(5,byteArrayOf(0x20,0))+AutoDiscoveryWire.frame(2,byteArrayOf())
        bytes.forEach { buffer.feed(byteArrayOf(it)) }
        assertEquals(listOf(5,2),got.map { it.type }); assertArrayEquals(byteArrayOf(0x20,0),got[0].payload)
    }
    @Test(expected=IllegalArgumentException::class) fun oversizedFrameRejected() {
        AutoDiscoveryBuffer {}.feed(byteArrayOf(0xff.toByte(),0xff.toByte(),0,5))
    }
    @Test(expected=java.io.EOFException::class) fun truncatedFrameRejected() {
        AutoDiscoveryWire.read(byteArrayOf(0,2,0,5,1).inputStream())
    }
    @Test fun fytRecordsAcrossReadsAndNoise() {
        val got=mutableListOf<String>(); val parser=FytAutoSerialWire { got.add(it) }
        "noise\n\nJH112233445566\n\nAA\n\nZB000200052000\n\n".toByteArray().forEach { parser.feed(byteArrayOf(it)) }
        assertEquals(listOf("JH112233445566","AA","ZB000200052000"),got)
        assertArrayEquals(byteArrayOf(0,2,0,5,32,0),FytAutoSerialWire.payload(got.last()))
    }
    @Test fun fytCommandChunksAndAddress() {
        val data=ByteArray(113) { it.toByte() }
        val commands=FytAutoSerialWire.commands(data).map { String(it) }
        assertEquals(listOf(107,107,33),commands.map { it.length })
        assertEquals(data.joinToString("") { "%02X".format(it.toInt() and 255) },commands.joinToString("") { it.removePrefix("AT#ZA").removeSuffix("\n\r") })
        assertEquals("11:22:33:AA:BB:CC",FytAutoSerialWire.address("112233aabbcc"))
        assertNull(FytAutoSerialWire.address("bad"))
    }
    @Test(expected=IllegalArgumentException::class) fun malformedHexRejected() { FytAutoSerialWire.payload("ZB0") }
    @Test fun oversizedSerialRecordRecovers() {
        val got=mutableListOf<String>(); val parser=FytAutoSerialWire { got.add(it) }
        parser.feed(("\n\n"+"X".repeat(9000)+"\n\nAA\n\n").toByteArray())
        assertEquals(listOf("AA"),got)
    }
}
