package dev.crown.headunit

import android.app.Activity
import android.os.*
import dev.crown.headunit.headunit.*
import dev.crown.headunit.media.FytModule
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** Synthetic repository effects and real Parcel/worker predicates; no native DSP writes. */
class DspEffectsProbeActivity:Activity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState);check(EmulatorPreview.enabled)
        val hardware=HeadunitRepository.get(this)
        fun profile(chip:Int) {
            hardware.previewDspFeedback(1,intArrayOf(chip))
            hardware.previewDspFeedback(10,intArrayOf(1));hardware.previewDspFeedback(72,intArrayOf(0));hardware.previewDspFeedback(74,intArrayOf(1))
            hardware.previewDspFeedback(18,intArrayOf(0,63));hardware.previewDspFeedback(9,intArrayOf(0,10));hardware.previewDspFeedback(20,intArrayOf(0,40))
            hardware.previewDspFeedback(56,intArrayOf(0,0));hardware.previewDspFeedback(56,intArrayOf(16,0))
            for(face in DspEffects.filters.keys)hardware.previewDspFeedback(31,intArrayOf(face,if(face in listOf(65552,131088))20 else 200))
        }
        fun bass(chip:Int) {
            for(face in DspEffects.bassFaces(hardware.sound)) {
                hardware.previewDspFeedback(29,intArrayOf(face,0));hardware.previewDspFeedback(30,intArrayOf(face,if(chip==12)30 else 0))
            }
            if(chip==12) { hardware.previewDspFeedback(28,intArrayOf(0));hardware.previewDspFeedback(64,intArrayOf(1));hardware.previewDspFeedback(65,intArrayOf(8)) }
        }
        when(intent.getStringExtra("stage")) {
            "chip12" -> { profile(12);File(filesDir,"dsp-effects-stage.txt").writeText("chip12");finish();return }
            "chip13" -> { profile(13);File(filesDir,"dsp-effects-stage.txt").writeText("chip13");finish();return }
            "bass12" -> { profile(12);bass(12);File(filesDir,"dsp-effects-stage.txt").writeText("bass12");finish();return }
            "bass13" -> { profile(13);bass(13);File(filesDir,"dsp-effects-stage.txt").writeText("bass13");finish();return }
            "timing13" -> {profile(13);hardware.previewDspFeedback(32,intArrayOf(1));hardware.previewDspFeedback(70,intArrayOf(60,70));for(face in DspEffects.delayFaces(hardware.sound))hardware.previewDspFeedback(34,intArrayOf(face,if(face==69632)25 else 0));File(filesDir,"dsp-effects-stage.txt").writeText("timing13");finish();return}
            "timingOff" -> {hardware.previewDspFeedback(32,intArrayOf(0));File(filesDir,"dsp-effects-stage.txt").writeText("timingOff");finish();return}
            "sub12" -> { profile(12);hardware.previewDspFeedback(27,intArrayOf(0,200));hardware.previewDspFeedback(13,intArrayOf(1));File(filesDir,"dsp-effects-stage.txt").writeText("sub12");finish();return }
            "sub13" -> { profile(13);hardware.previewDspFeedback(27,intArrayOf(0,80));hardware.previewDspFeedback(27,intArrayOf(256,120));hardware.previewDspFeedback(13,intArrayOf(1));File(filesDir,"dsp-effects-stage.txt").writeText("sub13");finish();return }
            "ampOther" -> { hardware.previewDspFeedback(1,intArrayOf(14));hardware.previewDspFeedback(13,intArrayOf(1));File(filesDir,"dsp-effects-stage.txt").writeText("ampOther");finish();return }
            "subUnknown" -> { hardware.previewDspFeedback(27,intArrayOf(0,251));hardware.previewDspFeedback(13,intArrayOf(2));File(filesDir,"dsp-effects-stage.txt").writeText("subUnknown");finish();return }
            "spatialUnknown" -> { hardware.previewDspFeedback(64,intArrayOf(2));hardware.previewDspFeedback(65,intArrayOf(11));File(filesDir,"dsp-effects-stage.txt").writeText("spatialUnknown");finish();return }
            "bassOverflow" -> { hardware.previewDspFeedback(29,intArrayOf(65536,12));File(filesDir,"dsp-effects-stage.txt").writeText("bassOverflow");finish();return }
            "typeUnknown" -> { hardware.previewDspFeedback(56,intArrayOf(16,1));File(filesDir,"dsp-effects-stage.txt").writeText("typeUnknown");finish();return }
            "typeChip7" -> { hardware.previewDspFeedback(1,intArrayOf(7));File(filesDir,"dsp-effects-stage.txt").writeText("typeChip7");finish();return }
            "delayOff" -> { hardware.previewDspFeedback(64,intArrayOf(0));finish();return }
            "enhancementOn" -> { hardware.previewDspFeedback(32,intArrayOf(1));finish();return }
            "unknownEnable" -> { hardware.previewDspFeedback(64,intArrayOf(2));hardware.previewDspFeedback(32,intArrayOf(2));finish();return }
            "trimOverflow" -> { hardware.previewDspFeedback(12,intArrayOf(0,15));finish();return }
            "chip7" -> { hardware.previewDspFeedback(1,intArrayOf(7));finish();return }
        }
        val report=JSONObject().put("scope","Synthetic DSP repository/UI plus real Binder Parcel and worker predicates; no hardware coefficients or acoustic/wake acceptance")
        try {
            check(hardware.audio(2,1));check(hardware.audio(15,0,20));check(hardware.audio(16,0,7));check(hardware.audio(1,0,15));check(hardware.audio(73,9))
            check(hardware.audio(29,65552,21));check(hardware.audio(29,65568,199))
            check(hardware.sound.filters[65552]==21 && hardware.sound.filters[65568]==199)
            check(hardware.audio(28,65536,7));check(hardware.audio(27,65536,12));check(!hardware.audio(28,65536,8))
            report.put("filterUnitsAndBassIndexBounds",true)
            hardware.previewDspFeedback(12,intArrayOf(0,15));check(hardware.sound.sources[0]==15 && hardware.sound.sourceValue(0)==10)
            check(!hardware.audio(6,0,11));check(hardware.audio(6,0,9));check(hardware.sound.sources[0]==9)
            report.put("sourceTrimUsesCoefficientLimitWithoutLosingReport",true)
            check(hardware.audio(64,0));check(!hardware.audio(32,69632,100));check(hardware.audio(64,1));check(hardware.audio(32,69632,100))
            check(hardware.sound.delays[69632]==100);check(!hardware.audio(32,69632,101))
            check(!hardware.audio(63,0,20));check(hardware.audio(30,1));check(hardware.audio(63,4,20));check(!hardware.audio(63,4,21))
            check(!hardware.audio(33,1073741824,20));report.put("independentEnablesAndNoopExcluded",true)
            for(kind in 3..6) {
                check(hardware.audio(24,kind));check(hardware.audio(2,1));check(hardware.audio(2,9))
                check(hardware.sound.frequencies[0]==20 && hardware.sound.q[0]==7 && hardware.sound.eq[0]==15)
            }
            check(hardware.sound.delays==mapOf(69632 to 25,73728 to 12,135168 to 12,139264 to 0))
            check(hardware.sound.values[64]==1 && hardware.sound.values[32]==0)
            report.put("groupDefaultsPreserveSavedEq",true)
            hardware.previewDspFeedback(31,intArrayOf(65568,201));check(!hardware.audio(29,65568,199));check(!hardware.audio(24,5))
            hardware.previewDspFeedback(31,intArrayOf(65568,200));check(hardware.audio(24,5))
            report.put("malformedFieldRetiresControlAndWholeReset",true)
        } catch(failure:Throwable) { report.put("success",false).put("error",failure.stackTraceToString());File(filesDir,"dsp-effects-probe.json").writeText(report.toString(2));finish();return }
        Thread({
            val frames=java.util.concurrent.CopyOnWriteArrayList<Pair<Int,List<Int>>>()
            val module=FytModule(this,4,emptyList(),{ _,_,_-> },{})
            try {
                fun field(name:String,value:Any) { module.javaClass.getDeclaredField(name).apply { isAccessible=true }.set(module,value) }
                val owner=object:Binder() {
                    override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
                        check(code==1 && flags and IBinder.FLAG_ONEWAY!=0)
                        data.enforceInterface(dev.crown.headunit.data.FytVehicleSource.MODULE_DESCRIPTOR)
                        val command=data.readInt();val values=data.createIntArray()!!;check(data.createFloatArray()==null && data.createStringArray()==null)
                        frames.add(command to values.toList());return true
                    }
                }
                field("running",true);field("binder",owner)
                val worker=module.javaClass.getDeclaredField("worker").apply { isAccessible=true }.get(module) as java.util.concurrent.ExecutorService
                fun drain() { val done=CountDownLatch(1);worker.execute { done.countDown() };check(done.await(30,TimeUnit.SECONDS)) }
                val expected=listOf(29 to listOf(65568,199),28 to listOf(65536,7),27 to listOf(65536,12),64 to listOf(1),32 to listOf(69632,100),30 to listOf(1),63 to listOf(4,20),24 to listOf(3),56 to listOf(16,2),56 to listOf(0,3),28 to listOf(65536,300),26 to listOf(1),65 to listOf(10),25 to listOf(256,120),7 to listOf(0),32 to listOf(65536,100))
                expected.forEach { (command,values)->module.send(command,values.toIntArray()) };drain();check(frames.toList()==expected)
                report.put("exactEffectAndDelayParcelFraming",true)
                val entered=CountDownLatch(1);val release=CountDownLatch(1)
                worker.execute { entered.countDown();check(release.await(30,TimeUnit.SECONDS)) };check(entered.await(30,TimeUnit.SECONDS))
                val revision=hardware.dspRevision
                module.send(32,intArrayOf(69632,1),allowed={hardware.dspRevision==revision && DspEffects.valid(hardware.sound,32,intArrayOf(69632,1))})
                val updated=CountDownLatch(1);runOnUiThread { hardware.previewDspFeedback(64,intArrayOf(0));updated.countDown() };check(updated.await(30,TimeUnit.SECONDS))
                release.countDown();drain();check(frames.size==expected.size)
                report.put("queuedDelayRejectedAfterDisableFeedback",true)
                val profilesDone=CountDownLatch(1)
                runOnUiThread {
                    try {
                        for(chip in listOf(12,13)) {
                            profile(chip);check(hardware.audio(1,0,15));check(hardware.audio(73,9))
                            check(hardware.audio(29,65552,250));check(hardware.audio(29,65568,30))
                            check(hardware.audio(29,131104,30)==(chip==13))
                            check(!hardware.audio(64,1));check(!hardware.audio(24,3))
                            check(hardware.audio(56,16,2));check(hardware.audio(56,0,3));check(!hardware.audio(56,0,1))
                            check(hardware.sound.filters[65552]==250 && hardware.sound.filters[65568]==30)
                            check(hardware.sound.filterTypes==mapOf(16 to 2,0 to 3))
                            hardware.previewDspFeedback(56,intArrayOf(16,1));check(!hardware.audio(56,16,3))
                            hardware.previewDspFeedback(56,intArrayOf(16,2))
                            check(hardware.audio(24,5));check(hardware.sound.filterTypes==mapOf(16 to 0,0 to 0))
                            check(hardware.sound.filters[65552]==20 && hardware.sound.filters[65568]==200)
                            check(hardware.audio(2,1));check(hardware.audio(2,9))
                            check(hardware.sound.frequencies[0]==63 && hardware.sound.q[0]==40 && hardware.sound.eq[0]==15)
                            bass(chip);check(hardware.audio(28,65536,if(chip==12)300 else 7))
                            check(hardware.audio(27,65536,if(chip==12)10 else 12))
                            check(!hardware.audio(27,65536,if(chip==12)11 else 13))
                            check(!hardware.audio(28,65536,if(chip==12)29 else 8))
                            if(chip==12) {
                                check(hardware.audio(26,1));check(hardware.audio(64,0));check(hardware.audio(65,10));check(!hardware.audio(65,11))
                                check(hardware.sound.values[64]==0 && hardware.sound.values[65]==10)
                            } else check(hardware.audio(27,131072,12))
                            check(hardware.audio(24,4));check(hardware.sound.bassFrequency[65536]==if(chip==12)30 else 0)
                            check(hardware.audio(2,1));check(hardware.audio(2,9))
                            check(hardware.sound.frequencies[0]==63 && hardware.sound.q[0]==40 && hardware.sound.eq[0]==15)
                            if(chip==12)check(hardware.sound.values[28]==0 && hardware.sound.values[64]==0 && hardware.sound.values[65]==0 && hardware.sound.values[26]==null)
                        }
                        profile(13);check(hardware.audio(1,0,15));check(hardware.audio(73,9))
                        hardware.previewDspFeedback(32,intArrayOf(1));hardware.previewDspFeedback(70,intArrayOf(60,70))
                        for(face in DspEffects.delayFaces(hardware.sound))hardware.previewDspFeedback(34,intArrayOf(face,10))
                        check(hardware.audio(32,65536,100));check(hardware.audio(32,139264,100));check(!hardware.audio(32,65536,101))
                        check(hardware.audio(30,0));check(!hardware.audio(32,69632,20));check(hardware.audio(24,3))
                        check(hardware.sound.values[32]==0 && hardware.sound.surroundPosition==25 to 25 && hardware.sound.delays[65536]==0)
                        check(hardware.audio(2,1));check(hardware.audio(2,9));check(hardware.sound.eq[0]==15 && hardware.sound.q[0]==40)
                        report.put("c7738TimingGatesGroupsAndResetKeepSavedEq",true)
                        report.put("du561C7738FiltersAndResetPreserveSavedEq",true).put("filterTypeSelectionsAndDefaultsPreserveCutoffsAndSavedEq",true).put("profileBassUnitsLimitsAndResetKeepSavedEq",true)
                    } catch(failure:Throwable) { report.put("profileError",failure.toString()) }
                    finally { profilesDone.countDown() }
                }
                check(profilesDone.await(30,TimeUnit.SECONDS));check(report.optBoolean("du561C7738FiltersAndResetPreserveSavedEq")) { report.toString() }
                val typeEntered=CountDownLatch(1);val typeRelease=CountDownLatch(1)
                worker.execute { typeEntered.countDown();check(typeRelease.await(30,TimeUnit.SECONDS)) };check(typeEntered.await(30,TimeUnit.SECONDS))
                val typeRevision=hardware.dspRevision
                module.send(56,intArrayOf(16,2),allowed={hardware.dspRevision==typeRevision && DspEffects.valid(hardware.sound,56,intArrayOf(16,2))})
                val typeUpdated=CountDownLatch(1)
                runOnUiThread { hardware.previewDspFeedback(56,intArrayOf(16,1));typeUpdated.countDown() };check(typeUpdated.await(30,TimeUnit.SECONDS))
                typeRelease.countDown();drain();check(frames.size==expected.size)
                report.put("queuedFilterTypeRejectedAfterInvalidFeedback",true)
                val spatialReady=CountDownLatch(1)
                runOnUiThread { profile(12);bass(12);spatialReady.countDown() };check(spatialReady.await(30,TimeUnit.SECONDS))
                val spatialEntered=CountDownLatch(1);val spatialRelease=CountDownLatch(1)
                worker.execute { spatialEntered.countDown();check(spatialRelease.await(30,TimeUnit.SECONDS)) };check(spatialEntered.await(30,TimeUnit.SECONDS))
                val spatialRevision=hardware.dspRevision
                module.send(65,intArrayOf(10),allowed={hardware.dspRevision==spatialRevision && DspEffects.valid(hardware.sound,65,intArrayOf(10))})
                val spatialUpdated=CountDownLatch(1)
                runOnUiThread { hardware.previewDspFeedback(65,intArrayOf(11));spatialUpdated.countDown() };check(spatialUpdated.await(30,TimeUnit.SECONDS))
                spatialRelease.countDown();drain();check(frames.size==expected.size)
                report.put("du561StereoSpatialAndQueuedInvalidFeedbackGuard",true)
                val subDone=CountDownLatch(1)
                runOnUiThread {
                    try {
                        for(chip in listOf(12,13)) {
                            profile(chip);hardware.previewDspFeedback(27,intArrayOf(0,80));hardware.previewDspFeedback(13,intArrayOf(1))
                            check(hardware.audio(25,0,90));check(!hardware.audio(25,0,0))
                            if(chip==13) {hardware.previewDspFeedback(27,intArrayOf(256,120));check(hardware.audio(25,256,130));check(hardware.sound.subFilters==mapOf(0 to 90,256 to 130))}
                            else check(!hardware.audio(25,256,130))
                            check(hardware.audio(7,0));check(hardware.sound.values[13]==0);check(!hardware.audio(36,1))
                        }
                        report.put("profileSubwooferCutoffsAndRealAmplifierCommand",true)
                    } catch(failure:Throwable) {report.put("subError",failure.toString())}
                    finally {subDone.countDown()}
                }
                check(subDone.await(30,TimeUnit.SECONDS));check(report.optBoolean("profileSubwooferCutoffsAndRealAmplifierCommand")) {report.toString()}
                val timingReady=CountDownLatch(1)
                runOnUiThread {hardware.previewDspFeedback(32,intArrayOf(1));hardware.previewDspFeedback(34,intArrayOf(69632,25));timingReady.countDown()};check(timingReady.await(30,TimeUnit.SECONDS))
                val timingEntered=CountDownLatch(1);val timingRelease=CountDownLatch(1)
                worker.execute {timingEntered.countDown();check(timingRelease.await(30,TimeUnit.SECONDS))};check(timingEntered.await(30,TimeUnit.SECONDS))
                val timingRevision=hardware.dspRevision
                module.send(32,intArrayOf(69632,26),allowed={hardware.dspRevision==timingRevision && DspEffects.valid(hardware.sound,32,intArrayOf(69632,26))})
                val timingOff=CountDownLatch(1)
                runOnUiThread {hardware.previewDspFeedback(32,intArrayOf(0));timingOff.countDown()};check(timingOff.await(30,TimeUnit.SECONDS))
                timingRelease.countDown();drain();check(frames.size==expected.size)
                report.put("queuedC7738DelayRejectedAfterSurroundDisable",true)
                report.put("success",true)
            } catch(failure:Throwable) { report.put("success",false).put("error",failure.stackTraceToString()) }
            finally { module.close();File(filesDir,"dsp-effects-probe.json").writeText(report.toString(2));runOnUiThread { finish() } }
        },"CrownDspEffectsProbe").start()
    }
}
