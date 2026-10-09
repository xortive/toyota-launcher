package dev.crown.headunit.projection

import android.os.IBinder
import android.os.Parcel

/** Stock native backend remains installed; no root, Toolkit transport or package replacement. */
class NativeProjectionClient {
    private val binder: IBinder = Class.forName("android.os.ServiceManager")
        .getMethod("getService",String::class.java).invoke(null,ProjectionProtocol.SERVICE) as? IBinder
        ?: error("CarplayServer is unavailable or inaccessible")
    init { check(binder.interfaceDescriptor==ProjectionProtocol.DESCRIPTOR) { "Unexpected receiver interface" } }
    fun command(command:Int,vararg values:Int):Int {
        val data=Parcel.obtain(); val reply=Parcel.obtain()
        try {
            data.writeInterfaceToken(ProjectionProtocol.DESCRIPTOR)
            values.forEach(data::writeInt)
            check(binder.transact(ProjectionProtocol.transaction(command),data,reply,0)) { "Receiver rejected command $command" }
            if(command==220 && reply.dataAvail()==0) return 0 // Native CarPlayUninit returns no payload.
            check(reply.dataAvail()>=4) { "Missing result for command $command" }
            return reply.readInt()
        } finally { data.recycle(); reply.recycle() }
    }
    fun wirelessNetwork(channel:Int,security:Int,band:Int,ssid:String,password:String):Int {
        require(channel in 0..196 && security in 0..2 && band in 0..1 && ssid.isNotBlank())
        return strings(225,intArrayOf(channel,security,band),arrayOf(ssid,password))
    }
    fun bluetoothIdentity(name:String,address:String):Int=strings(226,intArrayOf(),arrayOf(name,address))
    private fun strings(command:Int,values:IntArray,text:Array<String>):Int {
        val data=Parcel.obtain(); val reply=Parcel.obtain()
        try {
            data.writeInterfaceToken(ProjectionProtocol.DESCRIPTOR); values.forEach(data::writeInt); text.forEach(data::writeString)
            check(binder.transact(ProjectionProtocol.transaction(command),data,reply,0)); check(reply.dataAvail()>=4)
            return reply.readInt()
        } finally { data.recycle(); reply.recycle() }
    }
    /** Backend keeps one listener; register only after disabling the OEM Java frontend. */
    fun registerListener(listener:IBinder):Int {
        val data=Parcel.obtain(); val reply=Parcel.obtain()
        try {
            data.writeInterfaceToken(ProjectionProtocol.DESCRIPTOR)
            data.writeStrongBinder(listener)
            check(binder.transact(3,data,reply,0)) { "Listener registration rejected" }
            check(reply.dataAvail()>=4) { "Missing listener registration result" }
            return reply.readInt()
        } finally { data.recycle(); reply.recycle() }
    }
    fun state()=command(ProjectionProtocol.STATE)
    fun configure(viewport:ProjectionViewport) {
        check(state()==0) { "Disconnect phone before changing its viewport" }
        check(command(201,0)>=0) { "Receiver stop failed" }
        check(command(220)>=0) { "Receiver uninitialize failed" }
        check(command(218,*viewport.arguments())>=0) { "Viewport configuration failed" }
        check(command(214,1)>=0) { "RHD configuration failed" }
        check(command(219)>=0) { "Receiver initialize failed" }
        check(command(223,0)>=0) { "Day-mode configuration failed" }
    }
}

data class ProjectionViewport(val width:Int=1280,val height:Int=632,val fps:Int=25) {
    init { require(width>0 && height>0 && width%8==0 && height%8==0 && fps in 1..60) }
    fun arguments()=intArrayOf(0,0,width,height,width,height,221,(221.0*height/width+0.5).toInt(),0,1399222387,fps)
}
