package dev.crown.headunit.projection

import org.junit.Assert.*
import org.junit.Test

class AutoSessionPeerTest {
    @Test fun onlySessionReportsEstablishIdentityAndEquivalentReportsKeepIt() {
        val peer=AutoSessionPeer();assertNull(peer.address)
        assertTrue(peer.report("1234567890ab"));assertEquals("12:34:56:78:90:AB",peer.address)
        assertTrue(peer.report("12:34:56:78:90:ab"));assertEquals("12:34:56:78:90:AB",peer.address)
    }
    @Test fun placeholdersAndMalformedReportsCannotEstablishIdentity() {
        val peer=AutoSessionPeer()
        for(raw in listOf(null,"","not an address","02:00:00:00:00:00","000000000000","FFFFFFFFFFFF")) {
            assertFalse(peer.report(raw));assertNull(peer.address)
        }
        assertTrue(peer.report("12:34:56:78:90:01"))
    }
    @Test fun conflictingOrMalformedReportsRetireTrustForTheSession() {
        for(raw in listOf(null,"12:34:56:78:90:02")) {
            val peer=AutoSessionPeer();assertTrue(peer.report("12:34:56:78:90:01"))
            assertFalse(peer.report(raw));assertNull(peer.address)
            assertFalse(peer.report("12:34:56:78:90:01"));assertNull(peer.address)
        }
    }
    @Test fun retirementCannotBeUndoneByLatePairingReports() {
        val peer=AutoSessionPeer();peer.report("12:34:56:78:90:01");peer.retire()
        assertNull(peer.address);assertFalse(peer.report("12:34:56:78:90:01"))
    }
}
