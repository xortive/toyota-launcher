package dev.crown.headunit.projection

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** Signature/DUMP protected, read-only setup verification. Runtime operation never needs ADB. */
class ProjectionProvisioningReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val result=goAsync()
        val executor=Executors.newSingleThreadExecutor()
        val application=context.applicationContext
        executor.execute {
            var hotspot:WirelessHotspot?=null
            try {
                val controller=WirelessHotspot(application,Handler(Looper.getMainLooper()),{ task -> executor.execute(task) },{ _,_,_ -> },{ _,_,_ -> },{ })
                hotspot=controller
                val issue=controller.probe()
                result.resultCode=if(issue==null)0 else 1
                result.resultData=issue ?: "Privileged SoftAP/tethering preflight passed"
            } catch(e:Throwable) {
                result.resultCode=1; result.resultData="Privileged preflight failed (${e.javaClass.simpleName})"
            } finally { hotspot?.disposeObserver(); result.finish(); executor.shutdown() }
        }
    }
}
