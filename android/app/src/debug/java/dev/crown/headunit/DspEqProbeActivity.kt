package dev.crown.headunit

import android.app.Activity
import android.os.*
import dev.crown.headunit.headunit.*
import dev.crown.headunit.media.FytModule
import dev.crown.headunit.toolkit.ToolkitDescriptors
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** Synthetic EQ state and actual Parcel/replay scheduling; never calls hardware DSP code. */
class DspEqProbeActivity:Activity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState);check(EmulatorPreview.enabled)
        val hardware=HeadunitRepository.get(this)
        val stage=intent.getStringExtra("stage")
        fun profile(chip:Int) {
            hardware.previewDspFeedback(1,intArrayOf(chip))
            hardware.previewDspFeedback(37,intArrayOf(0))
            for((band,frequency) in DspEq.centers.withIndex().map {it.index to if(it.index==0 && chip !in listOf(17,18))63 else it.value}) {
                hardware.previewDspFeedback(18,intArrayOf(band,frequency))
                hardware.previewDspFeedback(9,intArrayOf(band,10))
                hardware.previewDspFeedback(20,intArrayOf(band,DspEq.defaultQ(chip)))
            }
            for((code,value) in listOf(10 to 1,72 to 0,74 to 1))hardware.previewDspFeedback(code,intArrayOf(value))
        }
        if(stage in listOf("chip12","chip13","chip14","chip15","chip16","chip17","chip18")) {profile(stage!!.removePrefix("chip").toInt());File(filesDir,"dsp-eq-stage.txt").writeText(stage);finish();return}
        if(stage=="chip7") { hardware.previewDspFeedback(1,intArrayOf(7));finish();return }
        if(stage=="saveClean") {hardware.previewDspFeedback(72,intArrayOf(0));File(filesDir,"dsp-eq-stage.txt").writeText(stage);finish();return}
        if(stage=="singleStd") {hardware.previewDspFeedback(74,intArrayOf(0));hardware.previewDspFeedback(72,intArrayOf(0));check(hardware.audio(2,1));File(filesDir,"dsp-eq-stage.txt").writeText(stage);finish();return}
        if(stage=="single") { hardware.previewDspFeedback(74,intArrayOf(0));finish();return }
        val result=JSONObject().put("scope","Synthetic repository EQ/save/reset state and real Binder Parcel/replay scheduling; no DSP hardware or acoustic/persistence acceptance")
        try {
            check(!hardware.audio(73,9));check(hardware.audio(2,1))
            check(hardware.audio(15,0,20));check(hardware.audio(16,0,7));check(hardware.audio(1,0,15))
            check(hardware.audio(73,9));check(hardware.audio(2,1));check(hardware.audio(16,0,80))
            check(hardware.audio(2,9));check(hardware.sound.q[0]==7 && hardware.sound.frequencies[0]==20 && hardware.sound.eq[0]==15)
            result.put("savedPresetRecallsFrequencyGainAndQ",true)
            hardware.sound.bands.forEach { check(hardware.audio(1,it,10)) }
            check(hardware.sound.q[0]==7 && hardware.sound.frequencies[0]==20)
            check(hardware.audio(2,1));check(hardware.audio(2,9));check(hardware.sound.eq[0]==10 && hardware.sound.q[0]==7)
            check(hardware.sound.values[72]==0 && !hardware.audio(73,10))
            result.put("flattenPreservesParametersAndCustomAutosave",true).put("multiSaveRequiresChangesAndCustomEditsAutosave",true)
            check(hardware.audio(24,1));check(hardware.audio(2,9))
            check(hardware.sound.q[0]==40 && hardware.sound.frequencies[0]==63)
            result.put("fullResetErasesSavedEq",true)
            hardware.previewDspFeedback(74,intArrayOf(0));check(!hardware.audio(73,9));check(!hardware.audio(2,9))
            result.put("multiCustomRequiresConfirmedCapability",true)
            hardware.previewDspFeedback(1,intArrayOf(7))
            check(!hardware.audio(16,0,40));check(!hardware.audio(24,1));check(hardware.sound.q.isEmpty())
            result.put("changedChipRetiresParametersAndControls",true)
            for(chip in listOf(12,13,14,15,16,17,18)) {
                profile(chip)
                val expectedFrequency=if(chip in listOf(17,18))20 else 24
                check(hardware.audio(15,0,24)==(chip !in listOf(17,18)));check(hardware.audio(16,35,80))
                check(hardware.sound.frequencies[0]==expectedFrequency && hardware.sound.q[35]==80)
                check(hardware.audio(73,9));check(hardware.audio(2,1));check(hardware.audio(16,35,7));check(hardware.audio(2,9))
                check(hardware.sound.q[35]==80 && hardware.sound.frequencies[0]==expectedFrequency)
                hardware.previewDspFeedback(74,intArrayOf(0));check(!hardware.audio(73,9))
                check(hardware.audio(24,1));check(!hardware.audio(24,0));check(!hardware.audio(24,3))
                check(hardware.sound.bands.size==36 && hardware.sound.frequencies[0]==20 && hardware.sound.q[0]==DspEq.defaultQ(chip))
                if(chip==15)check(hardware.sound.frequencies[4]==44 && hardware.sound.frequencies[21]==1260 && hardware.sound.frequencies[22]==1540 && hardware.sound.q.values.all {it==32})
                if(chip in listOf(14,16))check(hardware.sound.frequencies[4]==44 && hardware.sound.frequencies[13]==270 && hardware.sound.frequencies[14]==350 && hardware.sound.eq.values.all {it==10} && hardware.sound.q.values.all {it==DspEq.defaultQ(chip)})
            }
            result.put("du561AndC7738ParameterEditingAndStorageGates",true).put("c7738FcParameterSaveRecallAndResetDefaults",true).put("newDu561AppliedQStorageAndFrequencyRejected",true).put("c7739EditsSaveRecallAndOwnDefaults",true).put("norTdmSharedEqSaveResetDefaults",true)
        } catch(failure:Throwable) { result.put("error",failure.toString()).put("success",false);File(filesDir,"dsp-eq-probe.json").writeText(result.toString(2));finish();return }
        Thread({
            val queries=java.util.concurrent.CopyOnWriteArrayList<Int>();val callbacks=java.util.concurrent.atomic.AtomicInteger()
            val frames=java.util.concurrent.CopyOnWriteArrayList<Pair<Int,List<Int>>>()
            val registrations=java.util.concurrent.CopyOnWriteArrayList<Pair<Int,Int>>()
            val owner=object:Binder() {
                override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
                    data.enforceInterface(ToolkitDescriptors.MODULE)
                    if(code==3 || code==4) { data.readStrongBinder();val key=data.readInt();if(code==3)registrations.add(key to data.readInt());return true }
                    val key=data.readInt();val values=data.createIntArray();check(data.createFloatArray()==null);check(data.createStringArray()==null)
                    if(code==2) { check(values==null);queries.add(key);reply!!.writeNoException();reply.writeInt(1);reply.writeIntArray(intArrayOf(0,40));reply.writeFloatArray(null);reply.writeStringArray(null) }
                    else { check(flags and IBinder.FLAG_ONEWAY!=0);frames.add(key to values!!.toList()) }
                    return true
                }
            }
            val probe=ProbeToolkit(owner)
            val connected=CountDownLatch(1)
            // Code 25 (stock volume popup) is an event: registered without an initial value, never read or replayed.
            val module=FytModule(this,4,listOf(9,20,25),{ _,_,_->callbacks.incrementAndGet() },{ if(it)connected.countDown() },probe.toolkit)
            try {
                fun drain() { val done=CountDownLatch(1);module.afterQueued { done.countDown() };check(done.await(4,TimeUnit.SECONDS)) }
                module.start();check(connected.await(4,TimeUnit.SECONDS));drain()
                check(registrations.toList()==listOf(9 to 1,20 to 1,25 to 0) && queries.toList()==listOf(9,20) && callbacks.get()==2)
                result.put("eventRegisteredWithoutInitialValue",true)
                queries.clear();callbacks.set(0)
                module.refresh(listOf(20,20,9,25,99));drain()
                check(queries.toList()==listOf(20,9));check(callbacks.get()==2)
                result.put("profileReplayUsesRegisteredStateAndFreshCallbacks",true)
                module.send(16,intArrayOf(0,7));module.send(73,intArrayOf(9));module.send(24,intArrayOf(1));drain()
                check(frames.toList()==listOf(16 to listOf(0,7),73 to listOf(9),24 to listOf(1)))
                result.put("exactDspCommandParcelFraming",true)
                val release=CountDownLatch(1)
                probe.holdLane(4) { check(release.await(4,TimeUnit.SECONDS)) }
                module.refresh(listOf(20));probe.lose();release.countDown();drain()
                check(queries.size==2 && callbacks.get()==2);result.put("retiredModuleCannotReplayOldParameters",true)
                result.put("success",true)
            } catch(failure:Throwable) { result.put("success",false).put("error",failure.toString()) }
            finally { module.close();probe.close();File(filesDir,"dsp-eq-probe.json").writeText(result.toString(2));runOnUiThread { finish() } }
        },"CrownDspEqProbe").start()
    }
}
