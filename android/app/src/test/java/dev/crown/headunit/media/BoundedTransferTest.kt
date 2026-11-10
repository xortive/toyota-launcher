package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class BoundedTransferTest {
    @Test fun duplicatesDoNotConsumeCapacityOrFalselyReportTruncation() {
        val b=BoundedTransfer<String>(2); b.add("A"); b.add("B"); b.add("A")
        assertEquals(listOf("A","B"),b.toList()); assertFalse(b.overflowed)
        b.add("C"); assertTrue(b.overflowed); assertEquals(2,b.size)
    }
    @Test fun aNewTransferStartsEmptyWithoutAnOldOverflowFlag() {
        val b=BoundedTransfer<Int>(1); b.add(1); b.add(2); b.clear()
        assertTrue(b.isEmpty()); assertFalse(b.overflowed)
        b.add(3); assertEquals(listOf(3),b.toList()); assertTrue(b.isNotEmpty())
    }
}
