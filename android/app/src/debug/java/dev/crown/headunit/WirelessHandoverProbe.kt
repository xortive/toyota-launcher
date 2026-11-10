package dev.crown.headunit

import android.content.Context
import dev.crown.headunit.projection.*
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/** Synthetic discovery state on the actual receiver; only local sockets are opened. */
object WirelessHandoverProbe {
    private class Link(val local:Socket,val peer:Socket):AutoCloseable {
        fun exchange() {local.getOutputStream().write(42);check(peer.getInputStream().read()==42)}
        override fun close() {local.close();peer.close()}
    }
    private fun link(ip:String)=ServerSocket(0,1,InetAddress.getByName(ip)).use {server ->
        val peer=Socket(InetAddress.getByName(ip),server.localPort).apply {soTimeout=1000}
        Link(server.accept().apply {soTimeout=1000},peer)
    }
    fun verify(context:Context) {
        val scheduler=Executors.newSingleThreadScheduledExecutor()
        val receiver=AndroidAutoWirelessReceiver(context,{it()},scheduler,{}, {}, {_,_->},
            {_,_,_->error("Fixture handover failed")},{_,socket,_->socket.close()})
        fun seed(name:String,value:Any)=receiver.javaClass.getDeclaredField(name).apply {isAccessible=true}.set(receiver,value)
        val sockets=receiver.javaClass.getDeclaredField("sockets").apply {isAccessible=true}.get(receiver) as AutoWirelessSockets
        try {
            link("127.0.0.1").use {old ->
                check(sockets.accept(old.local))
                seed("attempt",41L);seed("desired","12:34:56:78:90:01");seed("sessionActive",true)
                seed("network",AutoWifiNetwork("ProbeOnly","fixture-only","192.0.2.1","12:34:56:78:90:AA",0,6))
                check(!receiver.prepareNext(42,"invalid"))
                check(!receiver.prepareNext(42,"12:34:56:78:90:01"))
                check(receiver.prepareNext(42,"12:34:56:78:90:02"))
                check(!receiver.prepareNext(43,"12:34:56:78:90:03"))
                link("::1").use {candidate ->
                    check(sockets.accept(candidate.local));old.exchange()
                    check(receiver.cancelNext());check(candidate.local.isClosed);old.exchange()
                }
                check(receiver.prepareNext(44,"12:34:56:78:90:03"))
                link("::1").use {candidate ->
                    check(sockets.accept(candidate.local));check(!receiver.commitNext(true));old.exchange()
                    old.local.close();check(!receiver.commitNext(false));check(receiver.commitNext(true))
                    candidate.exchange();receiver.sessionConnected();receiver.stop();check(candidate.local.isClosed)
                }
            }
        } finally {receiver.close();scheduler.shutdownNow()}
    }
}
