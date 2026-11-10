package dev.crown.headunit.projection

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import org.junit.Assert.*
import org.junit.Test

class AutoWirelessSocketsTest {
    private class Link(val local:Socket,val peer:Socket):AutoCloseable {
        override fun close() {local.close();peer.close()}
        fun exchange() {local.getOutputStream().write(42);assertEquals(42,peer.getInputStream().read())}
    }
    private fun link(ip:String="127.0.0.1"):Link = ServerSocket(0,1,InetAddress.getByName(ip)).use {server ->
        val peer=Socket(InetAddress.getByName(ip),server.localPort).apply {soTimeout=1000}
        Link(server.accept().apply {soTimeout=1000},peer)
    }
    @Test fun stagingAndRollbackPreserveUsableOldConnection() {
        link().use {old -> link("::1").use {next ->
            val sockets=AutoWirelessSockets()
            assertTrue(sockets.accept(old.local));assertTrue(sockets.begin())
            assertFalse(sockets.begin());assertTrue(sockets.accept(next.local))
            old.exchange();assertTrue(sockets.rollback())
            assertTrue(next.local.isClosed);assertFalse(old.local.isClosed);old.exchange()
            assertSame(old.local,sockets.current);assertFalse(sockets.staging)
        }}
    }
    @Test fun cleanCallbackCannotCommitBeforeOldTransportActuallyCloses() {
        link().use {old -> link("::1").use {next ->
            val sockets=AutoWirelessSockets();sockets.accept(old.local);sockets.begin();sockets.accept(next.local)
            assertFalse(sockets.commit(true));assertSame(old.local,sockets.current);old.exchange()
            old.local.close();assertFalse(sockets.commit(false));assertTrue(sockets.commit(true))
            assertSame(next.local,sockets.current);assertNull(sockets.candidate);assertFalse(sockets.staging)
            next.exchange()
        }}
    }
    @Test fun oldPeerReconnectCannotClaimCandidateSlot() {
        link().use {old -> link().use {reconnect ->
            val sockets=AutoWirelessSockets();sockets.accept(old.local);sockets.begin()
            assertFalse(sockets.accept(reconnect.local));assertTrue(reconnect.local.isClosed)
            assertNull(sockets.candidate);old.exchange()
        }}
    }
    @Test fun stopClosesBothOwnershipSlots() {
        link().use {old -> link("::1").use {next ->
            val sockets=AutoWirelessSockets();sockets.accept(old.local);sockets.begin();sockets.accept(next.local)
            assertTrue(sockets.clear());assertTrue(old.local.isClosed);assertTrue(next.local.isClosed)
            assertNull(sockets.current);assertNull(sockets.candidate);assertFalse(sockets.staging)
            assertFalse(sockets.commit(true));assertFalse(sockets.begin())
        }}
    }
    @Test fun disconnectedCandidateAndDuplicateAcceptDoNotReplaceOldOwner() {
        link().use {old -> link("::1").use {next -> link("::1").use {duplicate ->
            val sockets=AutoWirelessSockets();sockets.accept(old.local);sockets.begin();sockets.accept(next.local)
            assertFalse(sockets.accept(duplicate.local));assertTrue(duplicate.local.isClosed)
            next.local.close();old.local.close();assertFalse(sockets.commit(true))
            assertSame(old.local,sockets.current)
        }}}
    }
}
