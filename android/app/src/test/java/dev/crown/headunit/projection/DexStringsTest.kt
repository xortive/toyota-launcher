package dev.crown.headunit.projection
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test
class DexStringsTest {
    private fun dex(text:String):ByteArray {
        val data=ByteArray(118+text.length)
        val b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        b.put(byteArrayOf(100,101,120,10,48,51,53,0)); b.putInt(56,1); b.putInt(60,112); b.putInt(112,116)
        data[116]=text.length.toByte(); text.toByteArray().copyInto(data,117)
        return data
    }
    @Test fun readsOnlyStringTable() { assertEquals(listOf("factory-contract"),DexStrings.read(dex("factory-contract"))) }
    @Test(expected=IllegalArgumentException::class) fun rejectsBadMagic() { DexStrings.read(ByteArray(112)) }
    @Test(expected=IllegalArgumentException::class) fun rejectsOutOfBoundsTable() {
        val data=dex("test"); ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt(60,Int.MAX_VALUE); DexStrings.read(data)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsUnterminatedString() { val data=dex("test"); data[data.lastIndex]=1; DexStrings.read(data) }
}
