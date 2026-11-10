package dev.crown.headunit

import android.content.Context
import android.view.SurfaceView
import dev.crown.headunit.media.*
import dev.crown.headunit.model.PhoneState
import dev.crown.headunit.projection.*
import java.net.*
import java.util.concurrent.*

/** Actual GAL handover on local transports. Bluetooth/discovery readiness is explicitly synthetic. */
object AutoPhoneHandoverProbe {
    private fun link(ip:String)=ServerSocket(0,1,InetAddress.getByName(ip)).use {server ->
        val peer=Socket(InetAddress.getByName(ip),server.localPort).apply {soTimeout=1000}
        server.accept() to peer
    }
    fun verify(context:Context,view:SurfaceView,runtime:OemAutoRuntime,relinkOnly:Boolean=false) {
        val oldLink=link("127.0.0.1");val nextLink=link("::1")
        val owner=Executors.newSingleThreadScheduledExecutor()
        val completed=CompletableFuture<Boolean>()
        val sessions=java.util.concurrent.CopyOnWriteArrayList<AndroidAutoSession>()
        val sockets=AutoWirelessSockets()
        var ownerThread:Thread?=null
        fun run(action:()->Unit) {try {action()}catch(e:Throwable) {completed.completeExceptionally(e)}}
        fun dispatch(action:()->Unit) {if(Thread.currentThread()===ownerThread)run(action) else owner.execute {run(action)}}
        try {
            owner.execute {run {
                ownerThread=Thread.currentThread()
                val oldAddress="12:34:56:78:90:01";val nextAddress="12:34:56:78:90:02"
                var bt=BluetoothState(connected=true,phone=PhoneState(phase=2),address=oldAddress,values=mapOf(31 to 1),
                    devices=mapOf(oldAddress to BtDevice(oldAddress,"Old fixture",true),nextAddress to BtDevice(nextAddress,"New fixture",true)))
                val network=AutoWifiNetwork("FixtureOnly","fixture-only","192.0.2.1","12:34:56:78:90:AA",0,6)
                var discovery=0L;var starts=0;var responses=0
                lateinit var actor:AutoPhoneHandover
                lateinit var old:AndroidAutoSession
                check(sockets.accept(oldLink.first))
                actor=AutoPhoneHandover({AutoHandoverInputs(7,true,false,bt,if(relinkOnly)nextAddress else oldAddress)},
                    {id,_->check(!relinkOnly);discovery=id;sockets.begin()},
                    {address,allowed ->
                        check(allowed());bt=bt.copy(address=address)
                        actor.inputsChanged()
                        if(!relinkOnly) {
                            actor.verified(discovery);check(sockets.accept(nextLink.first))
                            actor.connection(discovery,AutoHandoverConnection(nextLink.first,network))
                        }
                        true
                    },{sockets.rollback()},{clean ->sockets.commit(clean)},
                    {response,done ->check(!relinkOnly);old.closeAfterResponse(response,done)},
                    {_,connection ->
                        check(!relinkOnly);check(oldLink.first.isClosed);check(responses==1);starts++
                        val next=AndroidAutoSession(context,runtime,::dispatch,{}, {}, {_,_->},
                            deviceState={bt},deviceInventory={state ->AutoDeviceInventory(state,state.devices.values.toList(),true)},disconnected={})
                        sessions.add(next);next.prepare(view,"12:34:56:78:90:AA",network)
                        next.startTransport(runtime.new("com.google.android.projection.transport.net.TcpTransport",connection.socket),false)
                        next.close {clean ->completed.complete(clean && starts==1 && responses==1)}
                        true
                    },{_,_->},{},{message ->completed.completeExceptionally(IllegalStateException(message))})
                old=AndroidAutoSession(context,runtime,::dispatch,{}, {}, {_,_->},
                    deviceState={bt},deviceInventory={state ->AutoDeviceInventory(state,state.devices.values.toList(),true)},
                    switchPhone={device,done ->actor.request(7,device,done)},
                    switchReply={request,status,reply ->
                        val recorded:(AutoSwitchStatus)->Unit={result ->check(result==AutoSwitchStatus.OK);responses++;reply(result)}
                        if(!actor.respond(request.id,status,recorded))recorded(status)
                        if(relinkOnly) {
                            check(starts==0 && responses==1 && !oldLink.first.isClosed && !old.ownershipReleased)
                            old.close {clean ->completed.complete(clean && starts==0 && responses==1)}
                        }
                    },disconnected={})
                sessions.add(old);old.prepare(view,"12:34:56:78:90:AA",network)
                old.startTransport(runtime.new("com.google.android.projection.transport.net.TcpTransport",oldLink.first),false)
                val gal=old.javaClass.getDeclaredField("gal").apply {isAccessible=true}.get(old)!!
                val receiver=runtime.field(gal,"galReceiver")
                runtime.call(receiver,"carConnectedDevicesRequestCallback")
                runtime.call(receiver,"userSwitchRequestCallback",runtime.new("com.google.android.projection.protocol.GalReceiver\$ConnectedDevice","New fixture",2))
            }}
            check(completed.get(12,TimeUnit.SECONDS)) {"Sequential native handover cleanup was not confirmed"}
        } finally {
            owner.execute {sessions.forEach {it.close()};sockets.clear()}
            owner.shutdown()
            oldLink.first.close();nextLink.first.close();oldLink.second.close();nextLink.second.close()
        }
    }
    fun verifyIgnoredFlush(context:Context,view:SurfaceView,runtime:OemAutoRuntime) {
        val link=link("127.0.0.1");val owner=Executors.newSingleThreadExecutor()
        val completed=CompletableFuture<Boolean>();var session:AndroidAutoSession?=null
        try {
            owner.execute {try {
                val created=AndroidAutoSession(context,runtime,{job ->owner.execute(job)}, {}, {}, {_,_->},disconnected={})
                session=created;created.prepare(view,"12:34:56:78:90:AA")
                created.startTransport(runtime.new("com.google.android.projection.transport.net.TcpTransport",link.first),false)
                val gal=created.javaClass.getDeclaredField("gal").apply {isAccessible=true}.get(created)!!
                // Native stop is first-wins. The subsequent MD request must not be reported flushed.
                runtime.call(gal,"stop",runtime.enum("com.google.android.projection.protocol.Transport\$StopReason","HU_BYEBYE"))
                check(created.closeAfterResponse({}) {clean ->
                    try {
                        check(!clean && created.ownershipReleased)
                        val lease=runtime.acquireReceiver();runtime.releaseReceiver(lease,true)
                        completed.complete(true)
                    } catch(e:Throwable) {completed.completeExceptionally(e)}
                })
            } catch(e:Throwable) {completed.completeExceptionally(e)}}
            check(completed.get(8,TimeUnit.SECONDS))
        } finally {owner.execute {session?.close()};owner.shutdown();link.second.close()}
    }
}
