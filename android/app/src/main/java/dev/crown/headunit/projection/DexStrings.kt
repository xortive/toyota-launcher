package dev.crown.headunit.projection

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads only the DEX string table, never executes or exports factory code/credentials. */
object DexStrings {
    fun read(bytes:ByteArray):List<String> {
        require(bytes.size>=112 && bytes.copyOfRange(0,4).contentEquals(byteArrayOf(100,101,120,10))) { "Invalid DEX header" }
        val data=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count=data.getInt(56); val table=data.getInt(60)
        require(count in 0..1_000_000 && table>=112 && table.toLong()+count.toLong()*4<=bytes.size) { "Invalid DEX string table" }
        return (0 until count).map { index ->
            var offset=data.getInt(table+index*4)
            require(offset in 112 until bytes.size) { "Invalid DEX string offset" }
            var lengthBytes=0
            do { require(offset<bytes.size && lengthBytes++<5); val value=bytes[offset++].toInt() and 255 } while(value and 128!=0)
            val start=offset
            while(offset<bytes.size && bytes[offset]!=0.toByte()) offset++
            require(offset<bytes.size) { "Unterminated DEX string" }
            // PEM credentials are ASCII; other modified UTF-8 strings need not be decoded exactly.
            bytes.copyOfRange(start,offset).toString(Charsets.UTF_8)
        }
    }
}
