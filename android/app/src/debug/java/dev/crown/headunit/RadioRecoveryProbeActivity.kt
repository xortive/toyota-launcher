package dev.crown.headunit

import android.app.Activity
import android.os.*
import android.widget.TextView
import dev.crown.headunit.media.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject

/** Real controller/executor/Bundle callbacks with a synthetic tuner; no radio JNI or power writes. */
class RadioRecoveryProbeActivity:Activity() {
    private var controller:NativeRadioController?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState);check(EmulatorPreview.enabled)
        setContentView(TextView(this).apply { text="Synthetic tuner recovery check" })
        val report=JSONObject().put("scope","Real controller worker/main callbacks with a synthetic tuner; no physical tuner, power or audio routing")
        val selected=java.util.concurrent.atomic.AtomicBoolean(true)
        val areaFails=java.util.concurrent.atomic.AtomicBoolean(false)
        val tuneFails=java.util.concurrent.atomic.AtomicBoolean(false)
        val opens=AtomicInteger();val tunes=AtomicInteger();val states=java.util.concurrent.CopyOnWriteArrayList<RadioState>()
        val blockedArea=java.util.concurrent.atomic.AtomicReference<(() -> Unit)?>(null)
        val target=object:RadioEngine {
            override val supported=true
            override val failureClass:String?=null
            override fun open()=opens.incrementAndGet()>1
            override fun tune(frequency:Int):Boolean { tunes.incrementAndGet();return !tuneFails.get() }
            override fun stop()=Unit
            override fun queryReply(type:Int,input:Bundle?):StockRadioEngine.Reply? {
                if(type==20)blockedArea.getAndSet(null)?.let { it();return null }
                if(type!=20 || areaFails.get())return null
                return StockRadioEngine.Reply(0,Bundle().apply {
                    putIntArray("radiorangs",intArrayOf(10800,8750,10,1710,520,10,7400,6500,10));putInt("RadioArea",1)
                })
            }
        }
        val radio=NativeRadioController(this,{ selected.get() },{ states.add(it) },{ _,_-> },{ target });controller=radio
        val initial=RadioState(connected=true,values=mapOf(0 to 65536,1 to 9900))
        radio.start(initial)
        Thread({
            fun await(message:String,predicate:()->Boolean) {
                val deadline=SystemClock.elapsedRealtime()+6000
                while(!predicate()) { check(SystemClock.elapsedRealtime()<deadline) { message };Thread.sleep(25) }
            }
            try {
                await("No startup failure") { states.any { it.nativeReady==false && it.issue?.contains("open unavailable")==true } }
                check(radio.handlesCommands);check(radio.command(13,intArrayOf(0,10100)))
                check(tunes.get()==0);report.put("openFailureVisibleAndNoModuleFallback",true)
                await("No recovery") { radio.available && states.any { it.nativeReady==true } }
                check(opens.get()==2);check(tunes.get()==1);report.put("boundedOpenRecoveryRestoresRememberedTune",true)
                areaFails.set(true)
                await("No query retirement") { !radio.available && states.last().issue?.contains("area unavailable")==true }
                check(!states.last().ready);report.put("mandatoryQueryRetiresReadiness",true)
                selected.set(false);radio.leave()
                val before=opens.get();Thread.sleep(2300)
                check(opens.get()==before);report.put("sourceExitCancelsPendingReopen",true)
                areaFails.set(false);selected.set(true);radio.start(initial)
                await("No source reentry") { radio.available && states.last().nativeReady==true }
                val entered=java.util.concurrent.CountDownLatch(1);val release=java.util.concurrent.CountDownLatch(1)
                val oldFailures=states.count { it.issue?.contains("area unavailable")==true };val oldOpens=opens.get()
                blockedArea.set { entered.countDown();check(release.await(5,java.util.concurrent.TimeUnit.SECONDS)) }
                check(entered.await(3,java.util.concurrent.TimeUnit.SECONDS))
                selected.set(false);radio.leave();selected.set(true);radio.start(initial);release.countDown()
                await("No replacement source after blocked query") { opens.get()>oldOpens && radio.available && states.last().nativeReady==true }
                check(states.count { it.issue?.contains("area unavailable")==true }==oldFailures)
                report.put("lateOldSourceQueryCannotRetireReplacement",true)
                tuneFails.set(true);radio.command(13,intArrayOf(0,10100))
                await("No tune retirement") { !radio.available && states.last().issue?.contains("tune unavailable")==true }
                report.put("failedTuneRetiresReadiness",true)
                radio.close();val afterClose=states.size;Thread.sleep(2300)
                check(states.size==afterClose);report.put("closedControllerCannotRecoverOrPublish",true)
                report.put("success",true)
            } catch(failure:Throwable) {
                report.put("success",false).put("error",failure.toString()).put("opens",opens.get()).put("tunes",tunes.get())
                    .put("availableAtFailure",radio.available).put("stateCount",states.size)
                    .put("lastReady",states.lastOrNull()?.nativeReady).put("lastIssue",states.lastOrNull()?.issue)
            }
            finally { radio.close();File(filesDir,"radio-recovery-probe.json").writeText(report.toString(2));runOnUiThread { finish() } }
        },"CrownRadioRecoveryProbe").start()
    }
    override fun onDestroy() { controller?.close();super.onDestroy() }
}
