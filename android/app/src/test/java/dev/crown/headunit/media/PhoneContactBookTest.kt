package dev.crown.headunit.media

import org.junit.Assert.*
import org.junit.Test

class PhoneContactBookTest {
    private val alex=Contact("Alex","+1 (555) 010-2040")
    @Test fun favoritesDeduplicateFormattedNumbersAndRemoveByNumber() {
        val book=PhoneContactBook().toggle(alex)!!
        assertTrue(book.favorite("+15550102040")); assertEquals(1,book.favorites.size)
        assertTrue(book.toggle(alex.copy(name="Renamed",number="+15550102040"))!!.favorites.isEmpty())
    }
    @Test fun favoriteLimitDoesNotRemoveExistingEntries() {
        var book=PhoneContactBook()
        repeat(100) { book=book.toggle(Contact("Entry $it","555${it.toString().padStart(7,'0')}"))!! }
        assertNull(book.toggle(Contact("Overflow","5559999999")))
        assertEquals(99,book.toggle(book.favorites.first())!!.favorites.size)
    }
    @Test fun speedDialSupportsNineExplicitReplaceableRemovableSlots() {
        val book=PhoneContactBook().assign(1,alex)!!.assign(9,Contact("Other","5550104020"))!!
        assertEquals(1,book.slot("+15550102040")); assertEquals(9,book.slot("5550104020"))
        assertNull(book.assign(0,alex)); assertNull(book.assign(10,alex))
        assertEquals("5550104020",book.assign(1,Contact("Other","5550104020"))!!.speedDial[1]!!.number)
        assertNull(book.assign(1,null)!!.speedDial[1])
    }
    @Test fun malformedNumbersCannotBecomeDialTargets() {
        for(number in listOf("", "  () ", "5550102040;999", "../cover.png", "x".repeat(65))) {
            assertNull(PhoneContactBook.key(number)); assertNull(PhoneContactBook().toggle(Contact("Bad",number)))
            assertNull(PhoneContactBook().assign(1,Contact("Bad",number)))
        }
        assertEquals("*123#",PhoneContactBook.key("*123#"))
    }
    @Test fun syncRefreshesNamesWithoutLosingFavoritesOrMissingSlots() {
        val book=PhoneContactBook().toggle(alex)!!.assign(1,alex)!!.assign(2,Contact("Missing","5550104020"))!!
        val next=book.reconcile(listOf(Contact("Alex updated","+15550102040")))
        assertEquals("Alex updated",next.favorites.single().name)
        assertEquals("Alex updated",next.speedDial[1]!!.name)
        assertEquals("Missing",next.speedDial[2]!!.name)
        assertEquals(next,next.reconcile(emptyList()))
        assertEquals(next,next.reconcile(listOf(Contact("Ambiguous A","+15550102040"),Contact("Ambiguous B","+15550102040"))))
    }
    @Test fun invalidOrMissingPolicyDefaultsToManual() {
        assertEquals(ContactSyncPolicy.MANUAL,ContactSyncPolicy.parse(null))
        assertEquals(ContactSyncPolicy.MANUAL,ContactSyncPolicy.parse("invalid"))
        assertEquals(ContactSyncPolicy.EACH_CONNECTION,ContactSyncPolicy.parse("EACH_CONNECTION"))
    }
    @Test fun automaticSyncRequiresALiveIdentifiedPhone() {
        val sync=AutomaticContactSync()
        sync.observe(null,true); assertNull(sync.request(ContactSyncPolicy.EACH_CONNECTION,false,false,false))
        sync.observe("A",false); assertNull(sync.request(ContactSyncPolicy.EACH_CONNECTION,false,false,false))
        sync.observe("A",true); assertEquals("A",sync.request(ContactSyncPolicy.EACH_CONNECTION,false,false,false))
        assertNull(sync.request(ContactSyncPolicy.EACH_CONNECTION,false,false,false))
    }
    @Test fun callsAndManualTransferDeferWithoutSpendingTheAttempt() {
        val sync=AutomaticContactSync(); sync.observe("A",true)
        assertNull(sync.request(ContactSyncPolicy.EACH_CONNECTION,false,false,true))
        assertNull(sync.request(ContactSyncPolicy.EACH_CONNECTION,false,true,false))
        assertEquals("A",sync.request(ContactSyncPolicy.EACH_CONNECTION,false,false,false))
    }
    @Test fun emptyCachePolicyDoesNotRefreshAnExistingBook() {
        val sync=AutomaticContactSync(); sync.observe("A",true)
        assertNull(sync.request(ContactSyncPolicy.WHEN_EMPTY,true,false,false))
        assertEquals("A",sync.request(ContactSyncPolicy.WHEN_EMPTY,false,false,false))
    }
    @Test fun disconnectAndPhoneChangeAllowOneNewAttempt() {
        val sync=AutomaticContactSync(); sync.observe("A",true)
        assertEquals("A",sync.request(ContactSyncPolicy.EACH_CONNECTION,true,false,false))
        sync.observe("A",true); assertNull(sync.request(ContactSyncPolicy.EACH_CONNECTION,true,false,false))
        sync.observe("A",false); sync.observe("A",true)
        assertEquals("A",sync.request(ContactSyncPolicy.EACH_CONNECTION,true,false,false))
        sync.observe("B",true); assertEquals("B",sync.request(ContactSyncPolicy.EACH_CONNECTION,true,false,false))
    }
    @Test fun successfulManualStartAlsoUsesThisConnectionsAttempt() {
        val sync=AutomaticContactSync(); sync.observe("A",true); sync.started("A")
        assertNull(sync.request(ContactSyncPolicy.EACH_CONNECTION,false,false,false))
        sync.forget("A"); assertNull(sync.request(ContactSyncPolicy.EACH_CONNECTION,false,false,false))
    }
    @Test fun manualPolicyNeverTriggersAnAutomaticRequest() {
        val sync=AutomaticContactSync(); sync.observe("A",true)
        assertNull(sync.request(ContactSyncPolicy.MANUAL,false,false,false))
        assertEquals("A",sync.request(ContactSyncPolicy.WHEN_EMPTY,false,false,false))
    }
}
