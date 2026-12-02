package dev.crown.headunit

import android.app.Activity
import android.os.*
import dev.crown.headunit.toolkit.ToolkitDescriptors
import dev.crown.headunit.headunit.StockVolumeDismissal
import dev.crown.headunit.media.FytModule
import java.io.File
import java.util.concurrent.*
import org.json.JSONObject

/** Real Handler and Toolkit worker/Parcel; synthetic window ordering, no headunit service or audio writes. */
class VolumeDismissalProbeActivity:Activity() {
    override fun onCreate(saved:Bundle?) {
        super.onCreate(saved);check(EmulatorPreview.enabled)
        val report=JSONObject().put("requestId",intent.getStringExtra("requestId"))
            .put("scope","Real Handler and Toolkit worker/Parcel; synthetic popup timing, no actual OEM window or audio")
        val handler=Handler(Looper.getMainLooper())
        val frames=CopyOnWriteArrayList<Pair<Int,List<Int>>>()
        val probe=ProbeToolkit(object:Binder() {
            override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
                check(code==1 && flags and IBinder.FLAG_ONEWAY!=0)
                data.enforceInterface(ToolkitDescriptors.MODULE)
                val command=data.readInt();val values=data.createIntArray()!!
                check(data.createFloatArray()==null && data.createStringArray()==null)
                frames.add(command to values.toList());return true
            }
        })
        val connected=CountDownLatch(1)
        val module=FytModule(this,4,emptyList(),{ _,_,_-> },{ if(it)connected.countDown() },probe.toolkit)
        val owned=java.util.concurrent.atomic.AtomicBoolean(true)
        val visible=java.util.concurrent.atomic.AtomicBoolean(true)
        val lane=StockVolumeDismissal({ delay,job->handler.postDelayed({job()},delay) },
            {handler.removeCallbacksAndMessages(null)},{owned.get()},{visible.get()},
            {guard->module.send(0,intArrayOf(-7),allowed=guard)})
        Thread({
            try {
                module.start();check(connected.await(4,TimeUnit.SECONDS))
                fun ui(job:()->Unit) { val done=CountDownLatch(1);runOnUiThread {try {job()} finally {done.countDown()} };check(done.await(4,TimeUnit.SECONDS)) }
                fun drain()=probe.drainLane(4)
                ui {lane.show()};drain()
                val elapsed=CountDownLatch(1);handler.postDelayed({elapsed.countDown()},450);check(elapsed.await(4,TimeUnit.SECONDS));drain()
                check(frames.toList()==List(4) {0 to listOf(-7)})
                report.put("boundedUiOnlyDismissals",true)
                val release=CountDownLatch(1)
                probe.holdLane(4) {check(release.await(4,TimeUnit.SECONDS))}
                ui {lane.show();owned.set(false);lane.cancel()}
                release.countDown();drain();check(frames.size==4)
                report.put("queuedCommandRetiredOnDisable",true)
                owned.set(true);visible.set(false)
                ui {lane.show()};drain()
                val settled=CountDownLatch(1);handler.postDelayed({settled.countDown()},450);check(settled.await(4,TimeUnit.SECONDS));drain()
                check(frames.size==5);report.put("noRetryAfterStockDismissal",true).put("success",true)
            } catch(failure:Throwable) {report.put("success",false).put("error",failure.toString())}
            finally {
                owned.set(false);uiClose(handler,lane);module.close();probe.close()
                File(filesDir,"volume-dismissal-probe.json").writeText(report.toString(2));runOnUiThread {finish()}
            }
        },"CrownVolumeDismissalProbe").start()
    }
    private fun uiClose(handler:Handler,lane:StockVolumeDismissal) {handler.post {lane.cancel()}}
}
