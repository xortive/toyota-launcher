package dev.crown.headunit.projection

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.io.*
import java.net.*
import java.util.UUID
import java.util.concurrent.Executors

/** Bluetooth bootstrap only. A successfully negotiated phone then connects to the local AP over TCP. */
class AndroidAutoWirelessReceiver(private val context:Context,private val dispatch:(()->Unit)->Unit,
    private val scheduler:ScheduledExecutorService,private val event:(String)->Unit,private val claim:(Long)->Unit,
    private val progress:(Long,String)->Unit,private val failed:(Long,String,Boolean)->Unit,private val connected:(Long,Socket,AutoWifiNetwork)->Unit) : AutoCloseable {
    private val io=Executors.newCachedThreadPool()
    private var runtime:OemAutoRuntime?=null
    private var messages:OemAutoDiscovery?=null
    @Volatile private var epoch=0
    private var desired:String?=null
    private var network:AutoWifiNetwork?=null
    private var send:((ByteArray)->Unit)?=null
    private var serialInput:FileInputStream?=null
    private var serialOutput:FileOutputStream?=null
    private var rfcommServer:BluetoothServerSocket?=null
    private var rfcomm:BluetoothSocket?=null
    private var tcpServer:ServerSocket?=null
    private val sockets=AutoWirelessSockets()
    private val tcp get()=sockets.accepting
    private data class Previous(val attempt:Long,val address:String,val network:AutoWifiNetwork?,val band:Int)
    private var previous:Previous?=null
    private var serialAddress:String?=null
    private var serialBuffer:AutoDiscoveryBuffer?=null
    private var negotiation:AutoWirelessNegotiation?=null
    private var attempt=0L
    private var sessionActive=false
    private var band=0
    private var retransmit:ScheduledFuture<*>?=null
    var claimed=false; private set
    val currentPhoneAddress get()=previous?.address ?: desired
    private fun post(generation:Int,stale:()->Unit={},task:()->Unit) { dispatch { if(epoch==generation)runCatching(task).onFailure { failure(it) } else stale() } }
    private fun failure(e:Throwable) {
        val id=attempt; val negotiating=claimed || send!=null
        if(previous==null || !cancelNext())stop()
        failed(id,"Wireless Android Auto failed (${(e.cause ?: e).javaClass.simpleName})",negotiating)
    }
    fun start(generation:Long,address:String?,preferredBand:Int) {
        val next=address?.let(FytAutoSerialWire::address) ?: return
        if(attempt==generation && desired==next)return
        stop(); attempt=generation; desired=next; band=preferredBand
        runCatching { startDiscovery() }.onFailure(::failure)
    }
    fun networkReady(generation:Long,value:AutoWifiNetwork) {
        if(attempt!=generation || !claimed)return
        network=value
        runCatching { listen(value); negotiate() }.onFailure(::failure)
    }
    fun sessionConnected() { sessionActive=true; retransmit?.cancel(false); retransmit=null }
    /** Stage discovery while the old TCP session stays live. Coordinator wiring owns readiness/response/retirement. */
    fun prepareNext(generation:Long,address:String):Boolean {
        val next=FytAutoSerialWire.address(address) ?: return false
        val old=desired ?: return false
        if(!sessionActive || network==null || next==old || previous!=null || !sockets.begin())return false
        previous=Previous(attempt,old,network,band)
        attempt=generation;desired=next;sessionActive=false;claimed=false
        retransmit?.cancel(false);retransmit=null
        send=null;serialBuffer=null;negotiation=null
        runCatching {rfcomm?.close()};rfcomm=null
        // Keep the one serial reader/RFCOMM listener and TCP listener. Reopening a
        // still-live serial read would create two consumers of the same device node.
        runCatching {serialOutput?.let {it.write("AT#QI\n\r".toByteArray(Charsets.US_ASCII));it.flush()} }
            .onFailure(::failure)
        return previous!=null
    }
    fun commitNext(retired:Boolean):Boolean {
        if(previous==null || !sockets.commit(retired))return false
        previous=null;return true
    }
    fun cancelNext():Boolean {
        val old=previous ?: return !sockets.staging
        if(!sockets.rollback())return false
        retransmit?.cancel(false);retransmit=null
        runCatching {rfcomm?.close()};rfcomm=null
        send=null;serialBuffer=null;negotiation=null
        attempt=old.attempt;desired=old.address;network=old.network;band=old.band
        sessionActive=sockets.current?.isClosed==false;claimed=sessionActive;previous=null
        // This restores TCP ownership only. It does not assert restoration of HFP.
        return sessionActive
    }
    private fun negotiate() {
        retransmit?.cancel(false); retransmit=null
        negotiation?.networkChanged(network,sessionActive,SystemClock.elapsedRealtime())
        if(negotiation?.verified==true && network!=null && !sessionActive) {
            val generation=epoch
            retransmit=scheduler.schedule({ if(epoch==generation)runCatching { negotiate() }.onFailure(::failure) },negotiation!!.retransmissionDelay(SystemClock.elapsedRealtime()),TimeUnit.MILLISECONDS)
        }
    }
    @SuppressLint("MissingPermission")
    private fun startDiscovery() {
        val file=File("/dev/auto_serial")
        val r=runtime ?: OemAutoRuntime(context).also { runtime=it }
        messages=OemAutoDiscovery(r)
        val generation=epoch
        if(file.exists()) {
            // Preflight both opens before starting threads. Never change device-node permissions here.
            val input=FileInputStream(file)
            val output=try { FileOutputStream(file) } catch(e:Exception) { input.close(); throw e }
            serialInput=input; serialOutput=output
            val parser=FytAutoSerialWire { record -> post(generation) { serialRecord(record) } }
            output.write("AT#QI\n\r".toByteArray(Charsets.US_ASCII)); output.flush()
            io.execute {
                try {
                    val bytes=ByteArray(512)
                    while(epoch==generation) { val count=input.read(bytes); if(count<0)throw EOFException("FYT Bluetooth serial closed"); parser.feed(bytes.copyOf(count)) }
                } catch(e:Exception) { if(epoch==generation)post(generation) { failure(e) } }
            }
            event("Wireless Android Auto listening through FYT Bluetooth")
        } else {
            if(Build.VERSION.SDK_INT>=31 && context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)return
            val adapter=context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
            if(!adapter.isEnabled)return
            val server=adapter.listenUsingRfcommWithServiceRecord("Android Auto Bluetooth RFCOMM",UUID.fromString("4de17a00-52cb-11e6-bdf4-0800200c9a66"))
            rfcommServer=server
            io.execute {
                try { while(epoch==generation) {
                    val socket=server.accept()
                    if(epoch!=generation) { socket.close(); break }
                    val address=socket.remoteDevice.address
                    post(generation,{ socket.close() }) {
                        if(!address.equals(desired,true) || rfcomm!=null)socket.close()
                        else {
                            rfcomm=socket
                            begin { bytes -> socket.outputStream.write(bytes); socket.outputStream.flush() }
                            io.execute { try {
                                while(epoch==generation) {
                                    val message=AutoDiscoveryWire.read(socket.inputStream)
                                    post(generation) { if(rfcomm===socket)receive(message) }
                                }
                            } catch(e:Exception) { post(generation) { if(rfcomm===socket)bluetoothDisconnected() } } }
                        }
                    }
                } } catch(e:Exception) { if(epoch==generation)post(generation) { failure(e) } }
            }
            event("Wireless Android Auto RFCOMM listener ready")
        }
    }
    private fun serialRecord(record:String) {
        when(record.take(2)) {
            "JH" -> {
                val next=FytAutoSerialWire.address(record.drop(2))
                if(next!=serialAddress) { bluetoothDisconnected(); serialAddress=next }
            }
            "AA" -> if(serialAddress==desired && send==null) {
                serialBuffer=AutoDiscoveryBuffer(::receive)
                begin { bytes -> FytAutoSerialWire.commands(bytes).forEach { serialOutput!!.write(it) }; serialOutput!!.flush() }
            }
            "ZB" -> if(serialAddress==desired)serialBuffer?.feed(FytAutoSerialWire.payload(record))
            "SS" -> bluetoothDisconnected()
        }
    }
    private fun begin(writer:(ByteArray)->Unit) {
        send=writer
        negotiation=AutoWirelessNegotiation(messages!!,::sendMessage,{
            claimed=true; claim(attempt); event("Android phone accepted wireless discovery")
        },{ milestone -> progress(attempt,milestone) }).also { it.begin(network?.band ?: band) }
    }
    private fun receive(message:AutoDiscoveryWire.Message) { negotiation?.receive(message); negotiate() }
    private fun sendMessage(type:Int,payload:ByteArray) { send?.invoke(AutoDiscoveryWire.frame(type,payload)) }
    private fun listen(value:AutoWifiNetwork) {
        if(tcpServer!=null)return
        val generation=epoch
        val server=ServerSocket().apply { reuseAddress=true; bind(InetSocketAddress(value.ip,3333)) }
        tcpServer=server
        io.execute { try { while(epoch==generation) {
            val socket=server.accept()
            post(generation,{ socket.close() }) {
                if(!claimed || tcp!=null || !value.accepts(socket.inetAddress.hostAddress ?: ""))socket.close()
                else if(sockets.accept(socket)) { socket.tcpNoDelay=true; socket.soTimeout=10000; progress(attempt,"tcp-accepted"); connected(attempt,socket,value) }
            }
        } } catch(e:Exception) { if(epoch==generation)post(generation) { if(tcpServer===server)failure(e) } } }
    }
    private fun bluetoothDisconnected() {
        retransmit?.cancel(false); retransmit=null
        send=null; serialBuffer=null; negotiation=null
        rfcomm?.close(); rfcomm=null
        if(tcp==null) { val wasClaimed=claimed; claimed=false; tcpServer?.close(); tcpServer=null; if(wasClaimed)failed(attempt,"Android Auto Bluetooth negotiation disconnected",true) }
    }
    fun stop() {
        epoch++; retransmit?.cancel(false); retransmit=null; sessionActive=false
        listOf<Closeable?>(tcpServer,rfcommServer,rfcomm,serialInput,serialOutput).forEach { runCatching { it?.close() } }
        sockets.clear();previous=null
        tcpServer=null; rfcommServer=null; rfcomm=null; serialInput=null; serialOutput=null
        desired=null; network=null; serialAddress=null; serialBuffer=null; send=null; claimed=false; negotiation=null
    }
    override fun close() { stop(); io.shutdownNow() }
}
