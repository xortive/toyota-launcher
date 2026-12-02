package dev.crown.headunit.projection

import android.os.IBinder
import android.os.Parcel

/** Stock native backend remains installed; no root, Toolkit transport or package replacement. */
class NativeProjectionClient private constructor(private val binder:IBinder):AutoCloseable {
    constructor():this(findBinder() ?: error("CarplayServer unavailable"))
    private var death:IBinder.DeathRecipient?=null
    fun onDeath(callback:()->Unit) {
        death?.let { binder.unlinkToDeath(it,0) }
        death=IBinder.DeathRecipient(callback).also { binder.linkToDeath(it,0) }
    }
    override fun close() { death?.let { runCatching { binder.unlinkToDeath(it,0) } }; death=null }
    fun applyAudioOff() {
        val properties=Class.forName("android.os.SystemProperties")
        val value=properties.getMethod("get",String::class.java,String::class.java).invoke(null,"persist.lsec.cp.audiooff","0") as String
        properties.getMethod("set",String::class.java,String::class.java).invoke(null,"sys.lsec.cp.audiooff",value)
    }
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
    fun configure(viewport:ProjectionViewport,driverSide:Int=0,branding:NativeProjectionBranding?=null,
        warning:(String)->Unit={}) {
        NativeReceiverConfiguration({ code,values -> command(code,*values) },Thread::sleep,
            branding?.let { { setBranding(it) } },warning).configure(viewport.arguments(),driverSide)
    }
    /** Exact OEM 213 order: label, PNG pathname, width, height (strings precede integers). */
    fun setBranding(branding:NativeProjectionBranding):Int {
        check(java.io.File(branding.path).isFile) { "CarPlay branding PNG unavailable" }
        val data=Parcel.obtain(); val reply=Parcel.obtain()
        try {
            data.writeInterfaceToken(ProjectionProtocol.DESCRIPTOR)
            data.writeString(branding.label); data.writeString(branding.path)
            data.writeInt(branding.width); data.writeInt(branding.height)
            check(binder.transact(ProjectionProtocol.transaction(213),data,reply,0)) { "Receiver rejected command 213" }
            check(reply.dataAvail()>=4) { "Missing result for command 213" }
            return reply.readInt()
        } finally { data.recycle(); reply.recycle() }
    }
    /** Do not use for warm-up, wireless requests, or adopting an already running session. */
    fun startPreflight():NativeStartPreflight {
        val properties=Class.forName("android.os.SystemProperties")
        val enabled=properties.getMethod("getInt",String::class.java,Int::class.javaPrimitiveType)
            .invoke(null,"sys.fyt.carplay",0) as Int
        val data=Parcel.obtain(); val reply=Parcel.obtain()
        try {
            data.writeInterfaceToken(ProjectionProtocol.DESCRIPTOR); data.writeInt(0)
            // OEM f.c.f returns -1 for an unsupported transaction; c.i normalizes it to 129.
            // A missing reply or Binder exception still indicates a real transport failure.
            val result=if(!binder.transact(ProjectionProtocol.transaction(227),data,reply,0)) -1 else {
                check(reply.dataAvail()>=4) { "Missing result for command 227" }
                reply.readInt()
            }
            return NativeStartPreflight.evaluate(enabled==1,result)
        } finally { data.recycle(); reply.recycle() }
    }
    fun bluetoothState(state:String):Int {
        val bundle=android.os.PersistableBundle().apply { putString("_btcmd",state) }
        val data=Parcel.obtain(); val reply=Parcel.obtain()
        try {
            data.writeInterfaceToken(ProjectionProtocol.DESCRIPTOR); data.writeInt(1); bundle.writeToParcel(data,0)
            check(binder.transact(ProjectionProtocol.transaction(229),data,reply,0)); check(reply.dataAvail()>=4)
            return reply.readInt()
        } finally { data.recycle(); reply.recycle() }
    }
    fun bluetoothBytes(bytes:ByteArray):Int {
        require(bytes.size in 1..65536)
        val data=Parcel.obtain(); val reply=Parcel.obtain()
        try {
            data.writeInterfaceToken(ProjectionProtocol.DESCRIPTOR); data.writeInt(bytes.size); data.writeByteArray(bytes)
            check(binder.transact(ProjectionProtocol.transaction(230),data,reply,0)); check(reply.dataAvail()>=4)
            return reply.readInt()
        } finally { data.recycle(); reply.recycle() }
    }
    companion object {
        private fun findBinder():IBinder?=Class.forName("android.os.ServiceManager")
            .getMethod("getService",String::class.java).invoke(null,ProjectionProtocol.SERVICE) as? IBinder
        /** Missing Binder permits bootstrap; explicit lookup/descriptor errors never trigger it. */
        fun find():NativeProjectionClient?=findBinder()?.let(::NativeProjectionClient)
    }
}

data class ProjectionViewport(val width:Int=1280,val height:Int=632,val fps:Int=60) {
    init { require(width>0 && height>0 && width%8==0 && height%8==0 && fps in 1..60) }
    fun arguments()=intArrayOf(0,0,width,height,width,height,221,(221.0*height/width+0.5).toInt(),0,1399222387,fps)
}
