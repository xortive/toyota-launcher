package dev.crown.headunit

import android.app.Activity
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.util.Log
import android.widget.TextView
import dev.crown.headunit.projection.ProjectionProtocol
import org.json.JSONObject
import java.io.File

/** Runs in Crown's ordinary app UID. Shell permission controls launch, never receiver access. */
class ProjectionProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this).apply { textSize = 20f; setPadding(24,24,24,24); text = "Checking receiver access…" }
        setContentView(text)
        Thread {
            val report = JSONObject().put("uid", Process.myUid()).put("sdk", android.os.Build.VERSION.SDK_INT)
                .put("stage", "passive-access").put("configurationChanged", false)
            try {
                val info = packageManager.getPackageInfo("com.syu.carlink", 0)
                report.put("receiverVersion", info.versionName).put("receiverVersionCode", if(android.os.Build.VERSION.SDK_INT>=28) info.longVersionCode else info.versionCode.toLong())
                val manager = Class.forName("android.os.ServiceManager")
                val binder = manager.getMethod("getService", String::class.java)
                    .invoke(null, ProjectionProtocol.SERVICE) as? IBinder
                    ?: error("Receiver service is unavailable or service lookup is denied")
                report.put("descriptor", binder.interfaceDescriptor).put("binderAlive", binder.isBinderAlive)
                check(binder.interfaceDescriptor == ProjectionProtocol.DESCRIPTOR) { "Unexpected receiver descriptor" }
                val request=Parcel.obtain(); val reply=Parcel.obtain()
                try {
                    request.writeInterfaceToken(ProjectionProtocol.DESCRIPTOR)
                    val accepted=binder.transact(ProjectionProtocol.transaction(ProjectionProtocol.STATE),request,reply,0)
                    report.put("stateTransactionAccepted",accepted).put("replyBytes",reply.dataSize())
                    check(accepted && reply.dataAvail()>=4) { "No receiver state reply" }
                    // Stock f.c.f reads a raw result integer, without readException().
                    val state=reply.readInt()
                    report.put("receiverState",state)
                    check(state in 0..4) { "Unexpected state result $state; access or wire format may differ" }
                    report.put("access", "available").put("gate", "partial: video, ownership, configuration and audio remain untested")
                    if(intent.getBooleanExtra("socketOnly",false)) {
                        try {
                            val socket=android.net.LocalServerSocket("/proc/mysocket")
                            try { report.put("videoSocket","available") } finally { socket.close() }
                        } catch(e:Exception) {
                            report.put("videoSocket","unavailable").put("videoSocketError",e.message)
                        }
                    }
                    if(intent.getBooleanExtra("ownership",false)) {
                        check(state==0) { "Ownership probe requires a disconnected phone" }
                        val stock=android.content.Intent().setComponent(android.content.ComponentName("com.syu.carlink","com.syu.carlink.CarLinkService"))
                        var stopRequested=false
                        try {
                            stopRequested=stopService(stock)
                            report.put("stockStopRequested",stopRequested)
                            if(intent.getBooleanExtra("ordinaryKill",false)) {
                                getSystemService(android.app.ActivityManager::class.java).killBackgroundProcesses("com.syu.carlink")
                                report.put("ordinaryBackgroundKillRequested",true)
                            }
                            Thread.sleep(500)
                            try {
                                val socket=android.net.LocalServerSocket("/proc/mysocket")
                                try { report.put("videoSocket","available") } finally { socket.close() }
                            } catch(e:Exception) {
                                report.put("videoSocket","unavailable").put("videoSocketError",e.message)
                            }
                            val surfaceRequest=Parcel.obtain(); val surfaceReply=Parcel.obtain()
                            try {
                                surfaceRequest.writeInterfaceToken(ProjectionProtocol.DESCRIPTOR)
                                surfaceRequest.writeInt(0) // No surface: disconnected-session capability check only.
                                val supported=binder.transact(4,surfaceRequest,surfaceReply,0)
                                report.put("nativeSurfaceTransactionAccepted",supported)
                                if(supported) report.put("nativeSurfaceReplyBytes",surfaceReply.dataSize())
                                report.put("gate",if(report.optString("videoSocket")!="available" && !supported)
                                    "blocked: Java video socket is occupied and native Surface transaction is unsupported"
                                    else "partial: video delivery, viewport, audio and platform sessions remain untested")
                            } finally { surfaceRequest.recycle(); surfaceReply.recycle() }
                        } finally {
                            if(stopRequested) {
                                try { startService(stock); report.put("stockServiceRestored",true) }
                                catch(e:Exception) { report.put("stockServiceRestored",false).put("restoreError",e.message) }
                            }
                        }
                    }

                } finally { request.recycle(); reply.recycle() }
            } catch(e:Exception) {
                val cause=e.cause ?: e
                report.put("access","blocked").put("errorType",cause.javaClass.name).put("error",cause.message ?: "No detail")
            }
            val result=report.toString(2)
            File(filesDir,"projection-probe.json").writeText(result)
            Log.i("CrownProjectionProbe",report.toString())
            runOnUiThread { text.text=result }
        }.start()
    }
}
