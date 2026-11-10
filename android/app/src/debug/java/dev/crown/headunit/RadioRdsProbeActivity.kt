package dev.crown.headunit

import android.app.Activity
import android.os.*
import android.widget.TextView
import dalvik.system.DexClassLoader
import dev.crown.headunit.media.*
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Invokes the captured Java callback entry, never loads FM JNI or opens/powers a tuner. */
class RadioRdsProbeActivity:Activity() {
    private var controller:NativeRadioController?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState);check(EmulatorPreview.enabled)
        setContentView(TextView(this).apply { text="Radio RDS callback contract check" })
        val apk=checkNotNull(intent.getStringExtra("apk"))
        val request=intent.getStringExtra("requestId")
        Thread({
            val report=JSONObject().put("requestId",request).put("scope","Captured factory Java Rdscallback/Handler plus real controller with synthetic tuner; no JNI callback or hardware acceptance")
            var registration:AutoCloseable?=null
            try {
                fun onMain(action:()->Unit) {
                    val done=CountDownLatch(1);var failure:Throwable?=null
                    runOnUiThread { try { action() } catch(t:Throwable) { failure=t } finally { done.countDown() } }
                    check(done.await(4,TimeUnit.SECONDS));failure?.let { throw it }
                }
                val loader=DexClassLoader(apk,codeCacheDir.absolutePath,null,classLoader)
                val bridge=StockRadioRdsBridge.prepare(loader)
                val callback=loader.loadClass("com.android.fmradio.FmService").getDeclaredMethod("Rdscallback",
                    Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType).apply { isAccessible=true }
                fun event(id:Int,data:Int=0) { check(callback.invoke(null,id,data,0,0)==0) }
                val application=loader.loadClass("com.lsec.core.frame.app.MyApplication").getField("myApp")
                check(application.get(null)==null)
                val stamp=AtomicInteger(1)
                val received=java.util.concurrent.CopyOnWriteArrayList<NativeRadioRdsEvent>()
                registration=bridge.listen(stamp::get) { _,e -> received.add(e) }
                onMain { for(id in 0..11)event(id,9810) };onMain {}
                check(received.map { it.id }.toSet()==setOf(0,1,2,6,7,8,9,10,11))
                check(application.get(null)==null)
                report.put("capturedCallbackIdsAndAfWithoutStockApplication",true)
                received.clear()
                onMain { event(11,1);event(11,2) };onMain {}
                check(received==listOf(NativeRadioRdsEvent(11,2)))
                report.put("burstCoalescesLatestPerEvent",true)
                received.clear()
                onMain { event(9,10010);stamp.incrementAndGet() };onMain {}
                check(received.isEmpty());report.put("queuedOldGenerationDiscarded",true)
                onMain { event(10);registration!!.close() };onMain {}
                event(9,10100);onMain {};check(received.isEmpty())
                report.put("retiredNativeCallbacksDiscarded",true)
                val normal=CountDownLatch(1)
                (loader.loadClass("com.lsec.core.util.UiNotifyEvent").getField("HANDLER_UI").get(null) as Handler).post { normal.countDown() }
                check(normal.await(3,TimeUnit.SECONDS));report.put("unrelatedHandlerMessagePreserved",true)
                val selected=java.util.concurrent.atomic.AtomicBoolean(true)
                val tunes=AtomicInteger()
                val snapshots=java.util.concurrent.CopyOnWriteArrayList<RadioState>()
                val target=object:RadioEngine {
                    override val supported=true
                    override val failureClass:String?=null
                    override fun open()=true
                    override fun tune(frequency:Int):Boolean { tunes.incrementAndGet();return true }
                    override fun stop()=Unit
                    override fun listen(generation:()->Int,callback:(Int,NativeRadioRdsEvent)->Unit)=bridge.listen(generation,callback)
                    override fun queryReply(type:Int,input:Bundle?):StockRadioEngine.Reply?=StockRadioEngine.Reply(0,Bundle().apply {
                        when(type) {
                            20 -> { putIntArray("radiorangs",intArrayOf(10800,8750,10,1710,520,10,7400,6500,10));putInt("RadioArea",1) }
                            22 -> putInt("rdsonoff",1)
                            26 -> { putInt("AFconfig",1);putInt("TAconfig",0);putInt("PTYconfig",4) }
                            27 -> { putInt("TPstate",1);putInt("TAstate",0);putInt("PTYstate",7) }
                            30 -> putByteArray("PSname","Fixture PS".toByteArray())
                            31 -> { putByteArray("Text","Fixture text".toByteArray());putInt("TextSize",12) }
                        }
                    })
                }
                val radio=NativeRadioController(this,{ selected.get() },{ snapshots.add(it) },{ _,_-> },{ target });controller=radio
                radio.start(RadioState(connected=true,values=mapOf(0 to 65536,1 to 9010)))
                fun await(predicate:()->Boolean) {
                    val deadline=SystemClock.elapsedRealtime()+4000
                    while(!predicate()) { check(SystemClock.elapsedRealtime()<deadline);Thread.sleep(20) }
                }
                await { radio.available && snapshots.lastOrNull()?.ready==true }
                val before=tunes.get();event(9,9810)
                await { snapshots.lastOrNull()?.frequency==9810 }
                check(tunes.get()==before && snapshots.last().station=="Fixture PS" && snapshots.last().trafficProgramme==true)
                report.put("controllerAfSwitchRefreshesWithoutRetuning",true)
                selected.set(false);radio.leave();event(9,10100)
                onMain {};await { !radio.available };check(snapshots.none { it.frequency==10100 });radio.close()
                report.put("sourceRetiresCallbackOwner",true).put("success",true)
            } catch(t:Throwable) { report.put("success",false).put("error",t.toString()).put("cause",t.cause?.toString()) }
            finally {
                registration?.close();controller?.close()
                File(filesDir,"radio-rds-probe.json").writeText(report.toString(2))
                runOnUiThread { finish() }
            }
        },"CrownRadioRdsProbe").start()
    }
    override fun onDestroy() { controller?.close();super.onDestroy() }
}
