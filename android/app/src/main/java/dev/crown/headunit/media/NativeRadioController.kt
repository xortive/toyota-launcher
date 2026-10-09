package dev.crown.headunit.media

import android.content.Context
import android.os.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** CC3L's ARM tuner has a native service, and does not publish settings/presets to module 1. */
class NativeRadioController(private val context:Context,private val active:()->Boolean,
    private val changed:(RadioState)->Unit,private val publish:(Int,IntArray)->Unit) {
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadScheduledExecutor()
    private val prefs=context.getSharedPreferences("radio",Context.MODE_PRIVATE)
    private var engine:StockRadioEngine?=null
    @Volatile var available=false; private set
    @Volatile private var searching=false
    @Volatile private var scan=false
    @Volatile private var epoch=0
    @Volatile private var state=RadioState()
    private var ranges:IntArray?=null
    private var thresholds=RadioSensitivity()
    fun start(initial:RadioState) {
        worker.execute {
            if(!active()) return@execute
            if(engine==null) engine=StockRadioEngine(context)
            if(!available) {
                if(engine?.open()!=true) return@execute
                val area=engine?.query(20,null) ?: return@execute
                val range=area.getIntArray("radiorangs") ?: return@execute
                if(range.size<9) return@execute
                ranges=range; available=true
                thresholds=runCatching { RadioSensitivity.parse(ProcessBuilder("/system/bin/getprop","persist.fyt.fm.default").start().inputStream.bufferedReader().use { it.readText() }) }.getOrDefault(RadioSensitivity())
                val defaults=area.getIntArray("defaultband")?.takeIf { it.size>=30 }?.mapIndexed { i,f -> (if(i<18)65536+i else i-18) to f }?.toMap().orEmpty()
                val presets=prefs.all.filter { it.key.startsWith("preset:") && it.value is Int }.mapKeys { it.key.substringAfter(':').toInt() }.mapValues { it.value as Int }
                state=initial.copy(connected=true,presets=defaults+initial.presets.filterValues { it>0 }+presets,values=initial.values+mapOf(
                    0 to prefs.getInt("band",initial.band ?: 65536),
                    17 to prefs.getInt("am-sensitivity",thresholds.am),18 to prefs.getInt("fm-sensitivity",thresholds.fm),19 to prefs.getInt("auto-sensitivity",1),23 to prefs.getInt("local",0)))
                area(area); refresh()
                if(state.frequency==null || state.frequency==0) {
                    val remembered=prefs.getInt("frequency:${state.band}",0)
                    if(remembered>0 && active()) tune(remembered)
                }
                emit()
                worker.scheduleWithFixedDelay({ if(active() && !searching) { refresh(); emit() } },1,1,TimeUnit.SECONDS)
            } else if(active()) {
                state.frequency?.takeIf { it>0 }?.let(::tune)
                emit()
            }
        }
    }
    private fun emit() { val snapshot=state; main.post { if(available) changed(snapshot) } }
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
    private fun refresh() {
        engine?.query(20,null)?.let(::area)
        engine?.query(19)?.takeIf { it.containsKey("isforcemono") }?.let { state=state.apply(21,intArrayOf(if(it.getInt("isforcemono")==0)1 else 0),null) }
        engine?.query(22)?.takeIf { it.containsKey("rdsonoff") }?.let { state=state.apply(15,intArrayOf(it.getInt("rdsonoff")),null) }
        engine?.query(26)?.let { b ->
            listOf("AFconfig" to 6,"TAconfig" to 9,"PTYtype" to 5).forEach { (key,code) -> if(b.containsKey(key)) state=state.apply(code,intArrayOf(b.getInt(key)),null) }
        }
        engine?.query(30)?.getByteArray("PSname")?.let { state=state.copy(station=String(it,Charsets.US_ASCII).trim('\u0000',' ')) }
        engine?.query(31)?.getByteArray("Text")?.let { state=state.copy(text=String(it,Charsets.US_ASCII).trim('\u0000',' ')) }
    }
    fun feedback(code:Int,ints:IntArray?,strings:Array<String>?) {
        if(!available || searching) return
        if(code==1 && (ints?.firstOrNull() ?: 0)>0 && ints?.firstOrNull()!=state.frequency) worker.execute { state=state.apply(code,ints,strings); emit() }
    }
    fun leave() { epoch++; scan=false; if(searching) Thread { engine?.stop() }.start() }
    private fun input(key:String,value:Int)=Bundle().apply { putInt(key,value) }
    private fun sensitivity():Int {
        val defaults=if(state.fm==false)thresholds.am else thresholds.fm
        val manual=state.values[if(state.fm==false)17 else 18] ?: defaults
        return (if(state.values[19]==1) defaults else manual)+(if(state.fm==true && state.values[23]==1)10 else 0)
    }
    private fun tune(frequency:Int):Boolean {
        if(engine?.tune(frequency)!=true) { state=state.copy(text="Tuning failed; try again"); return false }
        state=state.apply(1,intArrayOf(frequency),null)
        state.band?.let { prefs.edit().putInt("frequency:$it",frequency).apply() }
        val band=when(state.band) { 65536->0;65537->1;65538->2;0->3;1->4;else->0 }
        val flags=(if(state.values[22]==1)1 else 0) or (if(state.values[20]==1)2 else 0) or (if(state.values[21]==1)4 else 0) or (if(state.values[23]!=1)16 else 0)
        val wireFrequency=if(state.fm==true)frequency*10 else frequency
        main.post {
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
        if(!available) return false
        if(command==9 && scan) { leave(); worker.execute { state=state.apply(20,intArrayOf(0),null); emit() }; return true }
        if(searching) return true
        val generation=epoch
        worker.execute {
            if(!active() || epoch!=generation) return@execute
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
                    if(epoch==generation && active() && next!=null) tune(next)
                    searching=false; state=state.apply(22,intArrayOf(0),null)
                }
                7 -> state.presets[values.firstOrNull()]?.let { if(tune(it)) state=state.apply(3,intArrayOf(values[0]),null) }
                8 -> if(state.frequency!=null && values.isNotEmpty()) {
                    state=state.copy(presets=state.presets+(values[0] to state.frequency!!))
                    prefs.edit().putInt("preset:${values[0]}",state.frequency!!).apply()
                }
                9 -> { scan=true; scanNext(generation) }
                10 -> {
                    searching=true; state=state.apply(22,intArrayOf(1),null); emit()
                    val input=input("param0",state.minimum ?: 8750).apply { putInt("sensitivity",sensitivity()); if(state.fm==false)putInt("isuseam",1) }
                    val result=engine?.query(1,input)?.getShortArray("param0")
                    if(epoch==generation && active() && result!=null) {
                        val found=result.map { it.toInt() and 65535 }.map { if(state.fm==true && it<6400)it*10 else it }.filter { it in (state.minimum ?: 0)..(state.maximum ?: 0) }.distinct().take(6)
                        val offset=state.presetOffset
                        if(offset!=null && found.isNotEmpty()) {
                            val edit=prefs.edit(); var presets=state.presets
                            repeat(6) { i -> val key=offset+i; presets=presets-key; edit.remove("preset:$key") }
                            found.forEachIndexed { i,f -> presets=presets+(offset+i to f); edit.putInt("preset:${offset+i}",f) }
                            edit.apply(); state=state.copy(presets=presets); tune(found.first())
                        }
                    }
                    searching=false; state=state.apply(22,intArrayOf(0),null)
                }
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
                    val code=if(values[0]==0)17 else 18; val n=((state.values[code] ?: 0)+if(values[1]==-1)1 else -1).coerceIn(if(code==17)thresholds.amMin else thresholds.fmMin,if(code==17)thresholds.amMax else thresholds.fmMax)
                    state=state.apply(code,intArrayOf(n),null); prefs.edit().putInt(if(code==17)"am-sensitivity" else "fm-sensitivity",n).apply()
                }
                15 -> values.firstOrNull()?.let { state=state.apply(19,intArrayOf(it),null); prefs.edit().putInt("auto-sensitivity",it).apply() }
                16 -> values.firstOrNull()?.let { engine?.query(21,input("rdsonoff",it)) }
                17 -> values.firstOrNull()?.let { engine?.query(10,input("forcemono",if(it==0)1 else 0)) }
                18 -> values.firstOrNull()?.let { state=state.apply(23,intArrayOf(it),null); prefs.edit().putInt("local",it).apply() }
                19,20,21 -> values.firstOrNull()?.let { engine?.query(when(command){19->23;20->24;else->25},input("configdata",it)) }
            }
            if(!searching) refresh()
            emit()
        }
        return true
    }
    private fun scanNext(generation:Int) {
        if(!scan || epoch!=generation || !active()) { scan=false; state=state.apply(20,intArrayOf(0),null); emit(); return }
        searching=true; state=state.apply(20,intArrayOf(1),null); emit()
        val next=seek(true)
        if(epoch==generation && active() && next!=null) tune(next)
        searching=false; emit()
        worker.schedule({ scanNext(generation) },5,TimeUnit.SECONDS)
    }
}
