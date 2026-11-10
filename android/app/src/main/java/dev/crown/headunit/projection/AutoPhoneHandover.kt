package dev.crown.headunit.projection

import dev.crown.headunit.media.BluetoothState
import java.net.Socket

data class AutoHandoverInputs(val attempt:Long,val available:Boolean,val calling:Boolean,val bluetooth:BluetoothState,val projectionAddress:String?=null,val transferAvailable:Boolean=true) {
    override fun toString()="AutoHandoverInputs(available=$available,calling=$calling)"
}
data class AutoHandoverConnection(val socket:Socket,val network:AutoWifiNetwork) {
    override fun toString()="AutoHandoverConnection(closed=${socket.isClosed})"
}

/** Serialized owner of a staged transfer. Crown sends OK only for prepared transport; video readiness remains separate. */
class AutoPhoneHandover(private val source:()->AutoHandoverInputs,
    private val prepare:(Long,AutoDevice)->Boolean,
    private val connect:(String,()->Boolean)->Boolean,
    private val rollback:()->Boolean,private val commit:(Boolean)->Boolean,
    private val retire:(()->Unit,(Boolean)->Unit)->Boolean,
    private val start:(AutoDevice,AutoHandoverConnection)->Boolean,
    private val schedule:(Long,()->Unit)->Unit,private val cancelTimer:()->Unit,
    private val failed:(String)->Unit) {
    private class Operation(val attempt:Long,val discovery:Long,val device:AutoDevice,val old:String,val previousBluetooth:String?,
        val done:(AutoSwitchStatus)->Unit) {
        val relinkOnly=old==device.address
        var verified=false
        var connection:AutoHandoverConnection?=null
        var delivered=false
        @Volatile var retiring=false
        @Volatile var failure:AutoSwitchStatus?=null
    }
    @Volatile private var operation:Operation?=null
    private var sequence=0L
    fun handles(discovery:Long)=operation?.let {!it.relinkOnly && it.discovery==discovery}==true
    private fun paired(state:BluetoothState,address:String)=state.devices.values.any {
        it.paired && AutoDeviceAddress.normalize(it.address)==address
    }
    private fun usable(op:Operation):Boolean {
        val current=source();val bt=current.bluetooth
        return current.attempt==op.attempt && current.available && AutoDeviceAddress.normalize(current.projectionAddress)==op.old && !current.calling && bt.connected &&
            bt.powerOn==true && paired(bt,op.device.address) && (op.relinkOnly || current.transferAvailable)
    }
    private fun targetReady(op:Operation):Boolean {
        val bt=source().bluetooth
        return usable(op) && bt.linked && AutoDeviceAddress.normalize(bt.address)==op.device.address &&
            (op.relinkOnly || op.verified && op.connection?.socket?.let {it.isConnected && !it.isClosed}==true)
    }
    fun request(attempt:Long,device:AutoDevice,done:(AutoSwitchStatus)->Unit) {
        if(operation!=null) {done(AutoSwitchStatus.MULTIPLE_REQUESTS);return}
        val input=source();val bt=input.bluetooth
        val old=AutoDeviceAddress.normalize(input.projectionAddress)
        if(input.attempt!=attempt || !input.available || input.calling || !bt.connected || bt.powerOn!=true || old==null) {
            done(AutoSwitchStatus.INTERNAL_ERROR);return
        }
        if(!paired(bt,device.address)) {done(AutoSwitchStatus.INVALID_REQUEST);return}
        if(old!=device.address && !input.transferAvailable) {done(AutoSwitchStatus.WIFI_FAILED);return}
        if(old==device.address && bt.linked && AutoDeviceAddress.normalize(bt.address)==old) {done(AutoSwitchStatus.OK);return}
        val op=Operation(attempt,--sequence,device,old,AutoDeviceAddress.normalize(bt.address)?.takeIf {bt.linked},done);operation=op
        if(!op.relinkOnly) {
            val prepared=prepare(op.discovery,device)
            if(operation!==op)return
            if(!prepared) {operation=null;done(AutoSwitchStatus.NO_RFCOMM);return}
        }
        schedule(30000) {if(operation===op && !op.retiring)abort(op,AutoSwitchStatus.TIMEOUT)}
        if(!connect(device.address,{operation===op && !op.retiring && op.failure==null && usable(op)}))
            abort(op,AutoSwitchStatus.INTERNAL_ERROR)
    }
    fun verified(discovery:Long) {operation?.takeIf {!it.relinkOnly && it.discovery==discovery}?.let {it.verified=true;checkReady(it)}}
    fun connection(discovery:Long,value:AutoHandoverConnection) {
        val op=operation
        if(op?.connection?.socket===value.socket)return
        if(op==null || op.relinkOnly || op.discovery!=discovery || op.retiring || op.connection!=null) {value.socket.close();return}
        op.connection=value;checkReady(op)
    }
    fun inputsChanged() {operation?.takeUnless {it.retiring}?.let {op ->
        if(!usable(op))abort(op,if(source().bluetooth.powerOn==false)AutoSwitchStatus.BT_CLOSED_AFTER_START else AutoSwitchStatus.INTERNAL_ERROR) else checkReady(op)
    }}
    private fun checkReady(op:Operation) {
        if(operation!==op || op.delivered || op.failure!=null)return
        if(!usable(op)) {abort(op,AutoSwitchStatus.INTERNAL_ERROR);return}
        if(targetReady(op)) {
            op.delivered=true;op.done(AutoSwitchStatus.OK)
        }
    }
    fun discoveryFailed(discovery:Long,status:AutoSwitchStatus=AutoSwitchStatus.INCOMPATIBLE_PHONE) {
        operation?.takeIf {it.discovery==discovery && !it.retiring}?.let {abort(it,status)}
    }
    private fun restore(op:Operation) {
        val previous=op.previousBluetooth ?: return
        val input=source();val bt=input.bluetooth
        if(input.attempt==op.attempt && input.available && AutoDeviceAddress.normalize(input.projectionAddress)==op.old && !input.calling && bt.connected && bt.powerOn==true && paired(bt,previous) &&
            AutoDeviceAddress.normalize(bt.address)!=previous)connect(previous,{
                val live=source();(operation==null || operation===op && op.failure!=null) && live.attempt==op.attempt &&
                    live.available && AutoDeviceAddress.normalize(live.projectionAddress)==op.old && !live.calling && live.bluetooth.connected && live.bluetooth.powerOn==true
            })
    }
    private fun abort(op:Operation,status:AutoSwitchStatus) {
        if(operation!==op || op.failure!=null)return
        cancelTimer();op.failure=status
        val clean=op.relinkOnly || rollback();restore(op)
        if(!op.delivered) {operation=null;op.done(status)}
        if(!clean)failed("Phone-switch transport cleanup failed")
    }
    /** Consumes only the completion reply for this operation, never unrelated/overlap errors. */
    fun respond(id:Int,status:AutoSwitchStatus,response:(AutoSwitchStatus)->Unit):Boolean {
        val op=operation ?: return false
        if(op.device.id!=id || !op.delivered || op.retiring || status==AutoSwitchStatus.MULTIPLE_REQUESTS || status==AutoSwitchStatus.INVALID_REQUEST)return false
        val final=op.failure ?: if(status!=AutoSwitchStatus.OK || !targetReady(op))
            AutoSwitchStatus.INTERNAL_ERROR else AutoSwitchStatus.OK
        if(final!=AutoSwitchStatus.OK) {
            if(op.failure==null)abort(op,final)
            operation=null;response(final);return true
        }
        if(op.relinkOnly) {cancelTimer();operation=null;response(AutoSwitchStatus.OK);return true}
        op.retiring=true;cancelTimer()
        val accepted=retire({response(AutoSwitchStatus.OK)}) {clean ->
            if(operation!==op)return@retire
            if(!clean || !targetReady(op) || !commit(clean)) {
                rollback();operation=null;failed("Phone-switch receiver handover did not complete");return@retire
            }
            val connection=op.connection!!;operation=null
            if(!start(op.device,connection)) {connection.socket.close();failed("New Android Auto session could not start")}
        }
        if(!accepted) {
            op.retiring=false;abort(op,AutoSwitchStatus.INTERNAL_ERROR);operation=null
            response(AutoSwitchStatus.INTERNAL_ERROR)
        }
        return true
    }
    fun cancel() {
        val op=operation ?: return
        cancelTimer();operation=null;if(!op.relinkOnly)rollback()
        if(!op.retiring)restore(op)
    }
}
