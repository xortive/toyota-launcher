package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class PhoneHistoryTest {
    @Test fun strictNativeDatesSortAcrossCallCategories() {
        val old=RecentCall(4,"","5550102040","2026/10/09 10:42:00")
        val newest=RecentCall(6,"","5550104020","20261011171500")
        val middle=RecentCall(5,"","5550108060","2026-10-10 09:15:00")
        assertEquals(listOf(newest,middle,old),PhoneHistory.newestFirst(listOf(old,newest,middle)))
    }
    @Test fun invalidDatesStayUnknownAndKeepTheirRelativeOrder() {
        for(value in listOf("20260230093000","20260229093000","20261010256100","09 Oct 10:42","","99999999999999"))
            assertNull(PhoneHistory.timestamp(value))
        assertNotNull(PhoneHistory.timestamp("20240229093000"))
        val a=RecentCall(4,"","1","unknown A"); val b=RecentCall(5,"","2","unknown B")
        val known=RecentCall(6,"","3","20261010100000")
        assertEquals(listOf(known,a,b),PhoneHistory.newestFirst(listOf(a,known,b)))
    }
    @Test fun callerLookupNeverChoosesAnAmbiguousName() {
        val contacts=listOf(Contact("Alex","+1 (555) 010-2040"),Contact("Alex","+15550102040"),
            Contact("Jamie","5550104020"),Contact("Other","5550104020"),Contact("","5550108060"))
        val names=PhoneHistory.callerNames(contacts)
        assertEquals("Alex",names["+15550102040"])
        assertNull(names["5550104020"]); assertNull(names["5550108060"])
    }
}
