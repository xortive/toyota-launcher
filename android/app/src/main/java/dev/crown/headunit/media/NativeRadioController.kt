package dev.crown.headunit.media

import android.content.Context
import android.os.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** CC3L's ARM tuner has a native service, and does not publish settings/presets to module 1. */
class NativeRadioController(private val context:Context,private val active:()->Boolean,
    private val changed:(RadioState)->Unit,private val publish:(Int,IntArray)->Unit,
    private val engineFactory:(Context)->RadioEngine={ StockRadioEngine(it) }):AutoCloseable {
    @Volatile private var closed=false
    private fun eligible()=!closed && active()
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadScheduledExecutor()
    private val prefs=context.getSharedPreferences("radio",Context.MODE_PRIVATE)
    @Volatile private var engine:RadioEngine?=null
    @Volatile private var callbacks:AutoCloseable?=null
    private val rdsWork=NativeRadioRdsWork<RadioEngine>()
    @Volatile var available=false; private set
    @Volatile var handlesCommands=false; private set
    private val recovery=RadioRecovery()
    private var polling=false
    @Volatile private var searching=false
    @Volatile private var scan=false
    @Volatile private var epoch=0
    @Volatile private var state=RadioState()
    private var ranges:IntArray?=null
    private var thresholds=RadioSensitivity()
    private val scanLock=Any()
    private var sensitivityStep=10
    private fun range()=state.minimum?.let { low -> state.maximum?.let { high -> state.step?.let { RadioRange(low,high,it) } } }
    fun scanOrder()=runCatching { RadioScanOrder.valueOf(prefs.getString("scan-order","STRENGTH")!!) }.getOrDefault(RadioScanOrder.STRENGTH)
    fun scanOrder(value:RadioScanOrder) { prefs.edit().putString("scan-order",value.name).apply() }
    fun start(initial:RadioState) {
        if(closed)return
        val sourceEpoch=epoch
        worker.execute {
            if(!eligible() || epoch!=sourceEpoch) return@execute
            val lease=recovery.begin()
            if(!available)state=initial.copy(nativeReady=false)
            if(!polling) {
                polling=true
                worker.scheduleWithFixedDelay({
                    if(eligible() && available && !searching) {
                        val generation=epoch;val lease=recovery.generation
                        val healthy=runCatching { refresh() }.getOrDefault(false)
                        if(epoch==generation && eligible()) {
                            if(healthy)emit() else fail(lease,generation,RadioFailure.AREA)
                        }
                    }
                },1,1,TimeUnit.SECONDS)
            }
            initialize(initial,lease,sourceEpoch)
        }
    }
    private fun initialize(initial:RadioState,lease:Int,sourceEpoch:Int) {
        if(!recovery.current(lease) || epoch!=sourceEpoch || !eligible())return
        try {
            if(!available) {
                callbacks?.close();callbacks=null
                engine=engineFactory(context)
                val target=engine!!
                val backend=runCatching {
                    ProcessBuilder("/system/bin/getprop","sys.fyt.radio_type").start().inputStream.bufferedReader().use { it.readText().trim().toIntOrNull() }
                }.getOrNull()
                handlesCommands=NativeRadioOwnerProfile.nativeCommands(backend,target.supported,handlesCommands)
                if(!handlesCommands) { state=initial.copy(nativeReady=null,issue=null);emit();return }
                if(!target.supported) { fail(lease,sourceEpoch,RadioFailure.WRAPPER);return }
                if(!target.open()) { fail(lease,sourceEpoch,RadioFailure.OPEN);return }
                if(!eligible() || epoch!=sourceEpoch)return
                val area=target.query(20,null)
                val range=area?.getIntArray("radiorangs")
                if(range==null || range.size<9 || !validRanges(range)) { fail(lease,sourceEpoch,RadioFailure.AREA);return }
                if(!eligible() || epoch!=sourceEpoch)return
                ranges=range; available=true
                callbacks=target.listen({ if(eligible() && available && !searching)epoch else -1 }) { generation,event ->
                    if(rdsWork.offer(target,generation,event))runCatching { worker.execute {
                        val update=rdsWork.take() ?: return@execute
                        if(epoch!=update.generation || !eligible() || !available || searching || engine!==update.target)return@execute
                        update.frequency?.let { NativeRadioRdsEvent(9,it).switchedFrequency(state) }?.let { frequency ->
                            state=state.apply(1,intArrayOf(frequency),null)
                            state.band?.let { prefs.edit().putInt("frequency:$it",frequency).apply() }
                        }
                        if(refresh())emit() else fail(recovery.generation,update.generation,RadioFailure.AREA)
                    } }
                }
                if(epoch!=sourceEpoch || !eligible()) { callbacks?.close();callbacks=null;return }
                thresholds=runCatching { RadioSensitivity.parse(ProcessBuilder("/system/bin/getprop","persist.fyt.fm.default").start().inputStream.bufferedReader().use { it.readText() }) }.getOrDefault(RadioSensitivity())
                sensitivityStep=runCatching { ProcessBuilder("/system/bin/getprop","ro.fyt.sensstep").start().inputStream.bufferedReader().use { it.readText().trim().toInt() }.takeIf { it in 1..100 } ?: 10 }.getOrDefault(10)
                val defaults=area.getIntArray("defaultband")?.takeIf { it.size>=30 }?.mapIndexed { i,f -> (if(i<18)65536+i else i-18) to f }?.toMap().orEmpty()
                val presets=prefs.all.filter { it.key.startsWith("preset:") && it.value is Int }.mapKeys { it.key.substringAfter(':').toInt() }.mapValues { it.value as Int }
                state=initial.copy(connected=true,nativeReady=true,issue=null,presets=defaults+initial.presets.filterValues { it>0 }+presets,values=initial.values+mapOf(
                    0 to prefs.getInt("band",initial.band ?: 65536),
                    17 to prefs.getInt("am-sensitivity",thresholds.am),18 to prefs.getInt("fm-sensitivity",thresholds.fm),19 to prefs.getInt("auto-sensitivity",1),23 to prefs.getInt("local",0)))
                area(area); if(!refresh()) { fail(lease,sourceEpoch,RadioFailure.AREA);return }
                val remembered=state.frequency?.takeIf { it>0 } ?: prefs.getInt("frequency:${state.band}",0)
                if(remembered>0 && eligible() && !tune(remembered))return
            } else if(eligible()) {
                val frequency=state.frequency?.takeIf { it>0 }
                if(frequency!=null && !tune(frequency))return
            }
            if(epoch==sourceEpoch && eligible() && recovery.healthy(lease)) { state=state.copy(nativeReady=true,issue=null);emit() }
        } catch(_:Exception) { fail(lease,sourceEpoch,RadioFailure.AREA) }
    }
    private fun validRanges(r:IntArray)=r.size>=9 && r[0]>r[1] && r[2]>0
    private fun fail(lease:Int,sourceEpoch:Int,reason:RadioFailure) {
        if(epoch!=sourceEpoch || !eligible() || !recovery.current(lease))return
        val delay=recovery.failed(lease,reason)
        available=false
        callbacks?.close();callbacks=null
        scan=false;searching=false
        state=state.copy(nativeReady=false,station="",text="",receivedStereo=null,trafficProgramme=null,
            trafficAnnouncement=null,receivedProgrammeType=null,values=state.values-20-22,
            issue="Radio ${reason.name.lowercase()} unavailable${engine?.failureClass?.let { " ($it)" }.orEmpty()}. ${if(delay!=null)"Retrying…" else "Select Radio again to retry; check factory radio setup."}")
        emit()
        if(delay!=null)worker.schedule({ initialize(state,lease,sourceEpoch) },delay,TimeUnit.MILLISECONDS)
    }
    private var emitted:RadioState?=null
    private var emittedEpoch=-1
    /** The 1 s poll emits every second; a state already posted for this epoch is not posted again. */
    @Synchronized private fun emit() {
        val snapshot=state;val generation=epoch
        if(snapshot==emitted && generation==emittedEpoch)return
        emitted=snapshot;emittedEpoch=generation
        main.post { if(!closed && epoch==generation) changed(snapshot) }
    }
    private fun area(result:Bundle) {
        result.getIntArray("radiorangs")?.takeIf { it.size>=9 }?.let { ranges=it }
        if(result.containsKey("RadioArea")) state=state.apply(2,intArrayOf(result.getInt("RadioArea")-1),null)
        applyRange()
    }
    private fun applyRange() {
        val r=ranges ?: return
        val offset=if(state.fm==false)3 else if(state.values[2]==3 && state.band==65536)6 else 0
        if(r[offset]>r[offset+1] && r[offset+2]>0) state=state.copy(minimum=r[offset+1],maximum=r[offset],step=r[offset+2])
        state=state.apply(29,intArrayOf(if(r[3]>r[4] && r[5]>0)1 else 0),null)
    }
    private fun refresh():Boolean {
        val actualArea=engine?.query(20,null) ?: return false
        if(actualArea.getIntArray("radiorangs")?.let(::validRanges)!=true)return false
        area(actualArea)
        engine?.query(19)?.takeIf { it.containsKey("isforcemono") }?.let { state=state.apply(21,intArrayOf(if(it.getInt("isforcemono")==0)1 else 0),null) }
        engine?.query(22)?.takeIf { it.containsKey("rdsonoff") }?.let { state=state.apply(15,intArrayOf(it.getInt("rdsonoff")),null) }
        engine?.query(26,input("type",0))?.let { b ->
            state=NativeRadioFeedback.settings(state) { key -> if(b.containsKey(key))b.getInt(key) else null }
        }
        val stereo=if(state.fm==true)engine?.query(9)?.let { if(it.containsKey("monostero"))it.getInt("monostero") else null } else null
        val rds=if(state.fm==true && state.values[15]==1)engine?.query(27,input("type",0)) else null
        state=NativeRadioFeedback.reception(state,stereo) { key -> rds?.let { if(it.containsKey(key))it.getInt(key) else null } }
        val ps=if(rds!=null)engine?.query(30)?.getByteArray("PSname") else null
        val text=if(rds!=null)engine?.query(31) else null
        state=NativeRadioFeedback.text(state,ps,text?.getByteArray("Text"),text?.takeIf { it.containsKey("TextSize") }?.getInt("TextSize"))
        return true
    }
    fun feedback(code:Int,ints:IntArray?,strings:Array<String>?) {
        if(!available || searching) return
        val generation=epoch
        if(code==1 && (ints?.firstOrNull() ?: 0)>0 && ints?.firstOrNull()!=state.frequency) worker.execute {
            if(epoch==generation && available && eligible()) { state=state.apply(code,ints,strings); emit() }
        }
    }
    fun leave() {
        if(closed)return
        callbacks?.close();callbacks=null
        cancelScan()
        worker.execute { callbacks?.close();callbacks=null;recovery.retire();available=false;state=state.copy(nativeReady=if(handlesCommands)false else null,issue=null);emit() }
    }
    private fun cancelScan() {
        synchronized(scanLock) { epoch++; scan=false }
        val target=engine
        if(searching)Thread { target?.stop() }.start()
    }
    private fun input(key:String,value:Int)=Bundle().apply { putInt(key,value) }
    private fun sensitivity():Int {
        val defaults=if(state.fm==false)thresholds.am else thresholds.fm
        val manual=state.values[if(state.fm==false)17 else 18] ?: defaults
        return (if(state.values[19]==1) defaults else manual)+(if(state.fm==true && state.values[23]==1)10 else 0)
    }
    private fun tune(frequency:Int):Boolean {
        val generation=epoch
        if(engine?.tune(frequency)!=true) { fail(recovery.generation,generation,RadioFailure.TUNE); return false }
        if(!eligible() || epoch!=generation)return false
        state=state.apply(1,intArrayOf(frequency),null)
        state.band?.let { prefs.edit().putInt("frequency:$it",frequency).apply() }
        val band=when(state.band) { 65536->0;65537->1;65538->2;0->3;1->4;else->0 }
        val flags=(if(state.values[22]==1)1 else 0) or (if(state.values[20]==1)2 else 0) or (if(state.values[21]==1)4 else 0) or (if(state.values[23]!=1)16 else 0)
        val wireFrequency=if(state.fm==true)frequency*10 else frequency
        main.post {
            if(epoch!=generation || !eligible())return@post
            publish(26,intArrayOf(0,frequency))
            publish(26,intArrayOf(1,flags,band,0,(wireFrequency shr 16) and 255,(wireFrequency shr 8) and 255,wireFrequency and 255))
        }
        return true
    }
    private fun seek(up:Boolean,kind:Int=6):Int? {
        val frequency=state.frequency ?: state.minimum ?: return null
        val bundle=Bundle().apply {
            putFloat("startfreq",if(state.fm==true)frequency/100f else frequency.toFloat()); putInt("isup",if(up)1 else 0)
            putInt("sensitivity",sensitivity()); if(state.fm==false) putInt("isuseam",1)
        }
        val result=engine?.query(kind,bundle)?.getFloatArray("freqrssi")?.firstOrNull()?.takeIf { it>0 } ?: return null
        return state.nativeFrequency(result)
    }
    fun command(command:Int,values:IntArray):Boolean {
        if(!available && !handlesCommands) return false
        if(command==9 && (scan || searching)) { cancelScan(); worker.execute { state=state.apply(20,intArrayOf(0),null); emit() }; return true }
        if(searching) return true
        val generation=epoch
        worker.execute {
            if(!eligible() || epoch!=generation || !available) return@execute
            state=state.copy(issue=null)
            when(command) {
                3,4 -> {
                    val min=state.minimum; val max=state.maximum; val step=state.step; val current=state.frequency?.takeIf { it>0 } ?: state.minimum
                    if(min!=null && max!=null && step!=null && current!=null) {
                        val next=current+if(command==3)step else -step
                        tune(if(next>max)min else if(next<min)max else next)
                    }
                }
                5,6,22 -> {
                    searching=true; state=state.apply(22,intArrayOf(1),null); emit()
                    val next=seek(command!=6,if(command==22 && (state.values[5] ?: 0)>0)29 else if(command==22 && state.values[9]==1)28 else 6)
                    if(epoch==generation && eligible() && next!=null) tune(next)
                    searching=false; state=state.apply(22,intArrayOf(0),null)
                }
                7 -> state.presets[values.firstOrNull()]?.let { if(tune(it)) state=state.apply(3,intArrayOf(values[0]),null) }
                8 -> if(state.frequency!=null && values.isNotEmpty()) {
                    state=state.copy(presets=state.presets+(values[0] to state.frequency!!))
                    prefs.edit().putInt("preset:${values[0]}",state.frequency!!).apply()
                }
                9 -> { scan=true; scanNext(generation) }
                10 -> autostore(generation)
                11 -> if(values.isNotEmpty()) {
                    val band=values[0]
                    if(band in listOf(0,1,65536,65537,65538)) {
                        state=state.apply(0,intArrayOf(band),null); prefs.edit().putInt("band",band).apply(); applyRange()
                        val f=prefs.getInt("frequency:$band",state.minimum ?: 8750).coerceIn(state.minimum ?: 520,state.maximum ?: 10800)
                        tune(f)
                    }
                }
                12 -> values.firstOrNull()?.let { engine?.query(20,input("setradioarea",it+1))?.let(::area); applyRange(); state.minimum?.let(::tune) }
                13 -> values.getOrNull(1)?.let(::tune)
                14 -> if(values.size>=2) {
                    val code=if(values[0]==0)17 else 18; val n=((state.values[code] ?: 0)+if(values[1]==-1)sensitivityStep else -sensitivityStep).coerceIn(if(code==17)thresholds.amMin else thresholds.fmMin,if(code==17)thresholds.amMax else thresholds.fmMax)
                    state=state.apply(code,intArrayOf(n),null); prefs.edit().putInt(if(code==17)"am-sensitivity" else "fm-sensitivity",n).apply()
                }
                15 -> values.firstOrNull()?.let { state=state.apply(19,intArrayOf(it),null); prefs.edit().putInt("auto-sensitivity",it).apply() }
                16 -> values.firstOrNull()?.let { engine?.query(21,input("rdsonoff",it)) }
                17 -> values.firstOrNull()?.let { engine?.query(10,input("forcemono",if(it==0)1 else 0)) }
                18 -> values.firstOrNull()?.let { state=state.apply(23,intArrayOf(it),null); prefs.edit().putInt("local",it).apply() }
                19,20,21 -> values.firstOrNull()?.let { engine?.query(when(command){19->23;20->24;else->25},input("configdata",it)) }
            }
            if(epoch!=generation || !eligible())return@execute
            if(!searching && available && !refresh())fail(recovery.generation,generation,RadioFailure.AREA)
            if(epoch!=generation || !eligible())return@execute
            emit()
        }
        return true
    }
    private fun autostore(generation:Int) {
        val fm=state.fm ?: return
        val range=range() ?: return
        val band=state.band ?: return
        val lease=RadioScanLease(generation,band,range,state.values[2])
        searching=true; state=state.copy(issue=null).apply(22,intArrayOf(1),null); emit()
        var stage="Frequency-format query"
        try {
            val format=engine?.queryReply(33)?.status ?: error("Frequency format unavailable")
            val input=input("param0",range.minimum).apply { putInt("sensitivity",sensitivity()); if(!fm)putInt("isuseam",1) }
            stage="Native scan"
            val result=engine?.query(1,input) ?: error("Native scan failed")
            val frequencies=result.getShortArray("param0") ?: error("Scan frequencies unavailable")
            val strengths=result.getShortArray("param1") ?: error("Scan strength unavailable")
            stage="Region verification"
            val verified=engine?.query(20,null) ?: error("Region verification unavailable")
            check(verified.containsKey("RadioArea") && (verified.getIntArray("radiorangs")?.size ?: 0)>=9) { "Region verification incomplete" }
            area(verified)
            stage="Scan decoding"
            val slots=RadioAutostore.slots(fm,state.values[2],ranges ?: intArrayOf(),range)
            check(slots.isNotEmpty()) { "Compatible preset banks unavailable" }
            val plan=RadioAutostore.plan(RadioAutostore.decode(fm,format,frequencies,strengths,range),slots,range,scanOrder()) ?: error("No stations found; presets retained")
            val found=plan.selected
            synchronized(scanLock) {
                if(!lease.current(epoch,state.band,this.range(),eligible(),state.values[2]))return@synchronized
                val presets=plan.presets
                val edit=prefs.edit()
                presets.forEach { (key,f) -> edit.putInt("preset:$key",f) }
                val firstBand=if(fm)65536+(slots.first()-65536)/6 else slots.first()/6
                edit.putInt("band",firstBand).apply()
                state=state.copy(presets=state.presets+presets,presetNames=state.presetNames-slots.toSet(),issue="Stored ${found.size} ${if(fm)"FM" else "AM"} stations; ${slots.size-found.size} default slots")
                    .apply(0,intArrayOf(firstBand),null).apply(3,intArrayOf(slots.first()),null)
                applyRange(); tune(found.first().frequency)
            }
        } catch(failure:Exception) {
            if(lease.current(epoch,state.band,this.range(),eligible(),state.values[2]))state=state.copy(issue="$stage failed (${failure.javaClass.simpleName}); presets retained. Check radio setup and retry.")
        } finally {
            searching=false; state=state.apply(22,intArrayOf(0),null); emit()
        }
    }
    private fun scanNext(generation:Int) {
        if(!scan || !available || epoch!=generation || !eligible()) { scan=false; state=state.apply(20,intArrayOf(0),null); emit(); return }
        searching=true; state=state.apply(20,intArrayOf(1),null); emit()
        val next=seek(true)
        if(epoch==generation && eligible() && next!=null) tune(next)
        searching=false; emit()
        worker.schedule({ scanNext(generation) },5,TimeUnit.SECONDS)
    }
    override fun close() {
        closed=true
        callbacks?.close();callbacks=null
        synchronized(scanLock) { epoch++;scan=false }
        available=false
        worker.shutdownNow()
        // Tuner power belongs to the verified retained owner; do not power down or close its device here.
    }
}
