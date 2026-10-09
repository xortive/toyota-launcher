package dev.crown.headunit

import android.app.Service
import android.content.*
import android.os.*
import android.util.Log

/** ADB-only test entry point. DUMP is held by shell, not ordinary installed apps. */
class FytProbeService : Service() {
    private var bound=false
    private lateinit var requestIntent: Intent
    private val connection=object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            Thread {
                try {
                    val request=Parcel.obtain(); val response=Parcel.obtain()
                    val module=try {
                        request.writeInterfaceToken("com.syu.ipc.IRemoteToolkit"); request.writeInt(7)
                        check(binder.transact(1,request,response,0)); response.readException(); response.readStrongBinder()!!
                    } finally { request.recycle(); response.recycle() }
                    val intent=Intent(requestIntent)
                    val testId=intent.getStringExtra("testId") ?: "manual"
                    if(intent.getBooleanExtra("ampSweep",false)) {
                        // Explicit ADB diagnostic: raw byte range, without feedback subscriptions.
                        for(value in 255 downTo 40) {
                            val packet=Parcel.obtain()
                            try {
                                packet.writeInterfaceToken("com.syu.ipc.IRemoteModule")
                                packet.writeInt(1030)
                                packet.writeIntArray(intArrayOf(227,0x84,2,7,value))
                                packet.writeFloatArray(null); packet.writeStringArray(null)
                                check(module.transact(1,packet,null,IBinder.FLAG_ONEWAY))
                            } finally { packet.recycle() }
                        }
                        Log.i("CrownProbe","Sweep submitted: 216 amplifier values, 255 down to 40")
                        return@Thread
                    }
                    val command=intent.getIntExtra("command",-1)
                    val rawCan=intent.getBooleanExtra("rawCan",false)
                    val captureSeconds=intent.getIntExtra("captureSeconds",0)
                    require(captureSeconds in 0..60)
                    if(rawCan) require(command == -1) // Capture never sends a box command.
                    val values=intent.getStringExtra("values")!!.split(',').map { it.toInt() }.toIntArray()
                    require(command in setOf(-1,0,2,3,1000,1008,1009,1030,1042,33,34))
                    if(command==3) require(values.contentEquals(intArrayOf(40,0)))
                    if(command==2) {
                        require(values.size==2)
                        require(when(values[0]) {
                            1,2 -> values[1] in 0..14
                            3 -> values[1] in setOf(1,8)
                            4,5,6 -> values[1] in 2..12
                            7 -> values[1] in 40..63
                            else -> false
                        })
                    }
                    if(command==1030 && values.size>=5 && values[1]==0x84 && values[3]==7) require(values[4] in 40..255)
                    val latest=java.util.concurrent.ConcurrentHashMap<Int,String>()
                    val callback=object : Binder() {
                        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                            if(code!=1) return super.onTransact(code,data,reply,flags)
                            data.enforceInterface("com.syu.ipc.IModuleCallback")
                            val field=data.readInt(); val ints=data.createIntArray()
                            data.createFloatArray(); val strings=data.createStringArray()
                            if(field==1019) {
                                if(ints!=null) Log.i("CrownProbe","RawCAN $testId: ${ints.joinToString(",") { (it and 255).toString() }}")
                                return true
                            }
                            if(!strings.isNullOrEmpty()) Log.i("CrownProbe","Strings $field: ${strings.joinToString()}")
                            latest[field]=ints?.joinToString() ?: "null"
                            Log.i("CrownProbe","Feedback $field: ${ints?.joinToString()}")
                            return true
                        }
                    }
                    val fields=listOf(1000,1001,1005,10,11,12,13,14,15,16,18,19,20,21,27,28,136,137,138,139,140,141,142) + if(rawCan) listOf(1019) else emptyList()
                    for(field in fields) {
                        val subscription=Parcel.obtain()
                        try {
                            subscription.writeInterfaceToken("com.syu.ipc.IRemoteModule")
                            subscription.writeStrongBinder(callback); subscription.writeInt(field); subscription.writeInt(1)
                            module.transact(3,subscription,null,IBinder.FLAG_ONEWAY)
                        } finally { subscription.recycle() }
                    }
                    Thread.sleep(350)
                    Log.i("CrownProbe","Before $testId: ${org.json.JSONObject(latest.mapKeys { it.key.toString() })}")
                    val parcel=Parcel.obtain()
                    try {
                        parcel.writeInterfaceToken("com.syu.ipc.IRemoteModule"); parcel.writeInt(command)
                        parcel.writeIntArray(values); parcel.writeFloatArray(null); parcel.writeStringArray(null)
                        if(command>=0) check(module.transact(1,parcel,null,IBinder.FLAG_ONEWAY))
                        Log.i("CrownProbe","Sent $command: ${values.joinToString()}")
                    } finally { parcel.recycle() }
                    val explicitRelease=intent.getStringExtra("release")?.split(',')?.map { it.toInt() }?.toIntArray()
                    val releaseValues=explicitRelease ?: when {
                        command in setOf(0,33) && values.getOrNull(1)==1 -> intArrayOf(values[0],0)
                        command==1030 && values.size==5 && values[1] in setOf(0xe0,0xc6,0x3d) && values[4]==1 -> values.copyOf().also { it[4]=0 }
                        else -> null
                    }
                    if(releaseValues!=null) {
                        Thread.sleep(100)
                        val release=Parcel.obtain()
                        try {
                            release.writeInterfaceToken("com.syu.ipc.IRemoteModule"); release.writeInt(command)
                            release.writeIntArray(releaseValues); release.writeFloatArray(null); release.writeStringArray(null)
                            check(module.transact(1,release,null,IBinder.FLAG_ONEWAY))
                            Log.i("CrownProbe","Released $testId: ${releaseValues.joinToString()}")
                        } finally { release.recycle() }
                    }
                    Thread.sleep(if(rawCan) captureSeconds * 1000L else 1200L)
                    Log.i("CrownProbe","After $testId: ${org.json.JSONObject(latest.mapKeys { it.key.toString() })}")
                    for(field in fields) {
                        val subscription=Parcel.obtain()
                        try {
                            subscription.writeInterfaceToken("com.syu.ipc.IRemoteModule")
                            subscription.writeStrongBinder(callback); subscription.writeInt(field)
                            module.transact(4,subscription,null,IBinder.FLAG_ONEWAY)
                        } finally { subscription.recycle() }
                    }
                } catch(e: Exception) { Log.e("CrownProbe","Probe failed",e) }
                finally { Log.i("CrownProbe","Complete ${requestIntent.getStringExtra("testId") ?: "manual"}"); stopSelf() }
            }.start()
        }
        override fun onServiceDisconnected(name: ComponentName) { stopSelf() }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if(bound) { Log.e("CrownProbe","Busy: wait for Complete before sending another probe"); return START_NOT_STICKY }
        requestIntent=Intent(intent ?: return START_NOT_STICKY)
        bound=bindService(Intent("com.syu.ms.toolkit").setComponent(ComponentName("com.syu.ms","app.ToolkitService")),connection,BIND_AUTO_CREATE)
        if(!bound) stopSelf()
        return START_NOT_STICKY
    }
    override fun onDestroy() { if(bound) unbindService(connection); super.onDestroy() }
}
