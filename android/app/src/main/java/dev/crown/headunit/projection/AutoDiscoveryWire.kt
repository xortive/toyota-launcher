package dev.crown.headunit.projection

import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer

/** Stock wireless discovery: big-endian unsigned payload length, message type, protobuf payload. */
object AutoDiscoveryWire {
    data class Message(val type:Int,val payload:ByteArray)
    fun frame(type:Int,payload:ByteArray):ByteArray {
        require(type in 1..65535 && payload.size<=32767)
        return ByteBuffer.allocate(payload.size+4).putShort(payload.size.toShort()).putShort(type.toShort()).put(payload).array()
    }
    fun read(input:InputStream):Message {
        val stream=DataInputStream(input)
        val length=stream.readUnsignedShort(); require(length<=32767) { "Oversized discovery message" }
        val type=stream.readUnsignedShort(); require(type>0)
        return Message(type,ByteArray(length).also(stream::readFully))
    }
}

/** Bounded parser for FYT's newline-delimited external Bluetooth records. */
class FytAutoSerialWire(private val record:(String)->Unit) {
    private val bytes=java.io.ByteArrayOutputStream()
    private var newlines=0
    private var collecting=false
    fun feed(data:ByteArray) { data.forEach { b ->
        if(b.toInt()==10) {
            newlines++
            if(newlines==2) {
                if(collecting && bytes.size()>0)record(bytes.toString("US-ASCII"))
                collecting=true; bytes.reset(); newlines=0
            }
        } else {
            if(collecting) {
                repeat(newlines) { bytes.write(10) }; bytes.write(b.toInt())
                if(bytes.size()>8192) { collecting=false; bytes.reset() }
            }
            newlines=0
        }
    } }
    companion object {
        fun commands(data:ByteArray):List<ByteArray> {
            val hex=data.joinToString("") { "%02X".format(it.toInt() and 255) }
            return hex.chunked(100).map { ("AT#ZA"+it+"\n\r").toByteArray(Charsets.US_ASCII) }
        }
        fun payload(record:String):ByteArray {
            require(record.startsWith("ZB"))
            val text=record.drop(2); require(text.length%2==0 && text.length<=8192)
            return ByteArray(text.length/2) { text.substring(it*2,it*2+2).toInt(16).toByte() }
        }
        fun address(text:String):String? {
            val compact=text.replace(":","")
            return compact.takeIf { it.matches(Regex("[0-9a-fA-F]{12}")) }?.chunked(2)?.joinToString(":")?.uppercase()
        }
    }
}

class AutoDiscoveryBuffer(private val message:(AutoDiscoveryWire.Message)->Unit) {
    private var pending=ByteArray(0)
    fun feed(bytes:ByteArray) {
        require(pending.size+bytes.size<=65542) { "Discovery buffer overflow" }
        pending+=bytes
        while(pending.size>=4) {
            val size=((pending[0].toInt() and 255) shl 8) or (pending[1].toInt() and 255)
            require(size<=32767)
            if(pending.size<size+4)return
            val frame=pending.copyOfRange(0,size+4); pending=pending.copyOfRange(size+4,pending.size)
            message(AutoDiscoveryWire.read(frame.inputStream()))
        }
    }
}
