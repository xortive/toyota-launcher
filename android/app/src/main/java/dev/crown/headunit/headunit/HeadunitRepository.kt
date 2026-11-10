package dev.crown.headunit.headunit

import android.content.Context
import dev.crown.headunit.media.FytModule
import dev.crown.headunit.EmulatorPreview

class HeadunitRepository private constructor(context:Context) {
    @Volatile var sound=HeadunitState(); private set
    @Volatile var dspRevision=0L; private set
    var display=emptyMap<Int,Int>(); private set
    var displayConnected=false; private set
    var driverSide:Int?=null; private set
    private val observers=mutableSetOf<()->Unit>()
    private val events=mutableSetOf<(Int)->Unit>()
    private val previewSavedEq=mutableMapOf<Int,HeadunitState>()
    private var previewEqFrequencies=emptyMap<Int,Int>()
    private val audio=FytModule(context,4,listOf(1,37,2,3,4,8,9,10,11,12,13,14,15,16,18,20,25,26,27,28,29,30,31,32,34,38,56,65,63,64,70,72,74),{ code,ints,_->
        val profileChanged=code in listOf(1,37) && ints!=null && ints.isNotEmpty() && ints[0]!=sound.values[code]
        if(profileChanged)dspRevision++
        sound=sound.apply(code,ints); notifyChanged(); events.toList().forEach { it(code) }
        if(profileChanged)refreshEqFeedback()
    },{ connected -> dspRevision++;sound=if(connected)sound.copy(connected=true) else HeadunitState(); notifyChanged() })
    private val system=FytModule(context,0,listOf(3,4,31,32,33),{ code,ints,_->
        ints?.firstOrNull()?.let { display=display+(code to it) }; notifyChanged()
    },{ connected -> displayConnected=connected; if(!connected)display=emptyMap(); notifyChanged() })
    private val can=FytModule(context,7,listOf(1003),{ _,ints,_->
        ints?.firstOrNull()?.takeIf { it in 0..1 }?.let { driverSide=it; notifyChanged() }
    },{ _ -> })
    init {
        if(EmulatorPreview.enabled) {
            sound=HeadunitState(connected=true,maximumVolume=36,values=mapOf(1 to 11,37 to 0,72 to 0,74 to 1,2 to 18,3 to 0,4 to 1,10 to 0,11 to 0,14 to 1,15 to 10,16 to 12,26 to 5,13 to 1,38 to 1),q=(0..6).associateWith { 40 },
                eq=mapOf(0 to 10,1 to 10,2 to 10,3 to 10,4 to 10,5 to 10,6 to 10),
                frequencies=mapOf(0 to 63,1 to 160,2 to 400,3 to 1000,4 to 2500,5 to 6300,6 to 16000),
                sources=mapOf(0 to 5,2 to 5,3 to 5,6 to 5,7 to 5),balance=8,fade=8,subLowPass=80,subFilters=mapOf(0 to 80))
            sound=DspEffects.previewReset(DspEffects.previewReset(DspEffects.previewReset(DspEffects.previewReset(sound,3),4),5),6)
            displayConnected=true; display=mapOf(4 to 0,31 to 65,32 to 65,33 to 35); driverSide=0
            previewEqFrequencies=sound.frequencies
        } else { audio.start(); system.start(); can.start() }
    }
    private fun refreshEqFeedback() {
        // Scalar DSP state is retired on a chip change too. Never replay popup-event 25.
        audio.refresh(listOf(2,3,4,8,9,10,11,12,13,14,15,16,18,20,26,27,28,29,30,31,32,34,38,56,65,63,64,70,72,74))
    }
    fun previewDspFeedback(code:Int,values:IntArray) {
        if(!EmulatorPreview.enabled)return
        if(code in listOf(1,37) && values.firstOrNull()!=sound.values[code]) { dspRevision++;previewSavedEq.clear() }
        sound=sound.apply(code,values);notifyChanged()
    }
    fun observe(observer:()->Unit) { observers.add(observer); observer() }
    fun unobserve(observer:()->Unit) { observers.remove(observer) }
    fun observeEvents(observer:(Int)->Unit) { events.add(observer) }
    fun unobserveEvents(observer:(Int)->Unit) { events.remove(observer) }
    private fun notifyChanged() { observers.toList().forEach { it() } }
    fun volumeStep(up:Boolean) {
        val command=sound.volumeStepCommand(up) ?: return
        if(EmulatorPreview.enabled) { sound=sound.apply(2,intArrayOf((sound.volume!!+if(up)1 else -1).coerceIn(0,sound.knownVolumeMaximum ?: 40))); notifyChanged(); events.toList().forEach { it(2) } }
        else audio.send(command.command,command.values)
    }
    fun mute() {
        if(!sound.connected || sound.muted==null) return
        if(EmulatorPreview.enabled) { sound=sound.apply(3,intArrayOf(if(sound.muted==true)0 else 1)); notifyChanged(); events.toList().forEach { it(3) } }
        else audio.send(0,intArrayOf(-5))
    }
    /** Stock VOL_HIDE_UI only dismisses its popup; it does not alter volume or mute. */
    fun hideStockVolume(allowed:()->Boolean) { if(sound.connected) audio.send(0,intArrayOf(-7),allowed={ sound.connected && allowed() }) }
    fun audio(command:Int,vararg values:Int):Boolean {
        if(!sound.connected) return false
        val valid=when(command) {
            1 -> values.size==2 && sound.eqValue(values[0],values[1])!=null
            2 -> values.size==1 && (values[0] in 0..8 || values[0] in DspEq.slots(sound))
            3 -> values.size==2 && values.all { it in 0..16 }
            5,8,9 -> values.size==1 && values[0] in 0..1
            7 -> DspSubwoofer.amplifierValid(sound,values)
            6 -> values.size==2 && sound.sourceWriteAllowed(values[0],values[1])
            10,11 -> values.size==1 && values[0] in 0..20
            23 -> DspSubwoofer.levelValid(sound,values)
            25 -> DspSubwoofer.valid(sound,values)
            15,16,73 -> DspEq.valid(sound,command,values)
            24 -> DspEq.valid(sound,command,values) || DspEffects.valid(sound,command,values)
            26,27,28,29,30,32,56,63,64,65 -> DspEffects.valid(sound,command,values)
            else -> false
        }
        if(!valid) return false
        val revision=dspRevision
        if(EmulatorPreview.enabled) {
            val defaults=if(sound.values[1] in listOf(12,13,14,15,16,17,18))DspEq.defaultCenters(sound.values[1]).withIndex().associate {it.index to it.value} else previewEqFrequencies
            val editedCustom=DspEq.isCustomSlot(sound.values[10])
            val modified=if(sound.values[74]==1 && !editedCustom)1 else sound.values[72] ?: 0
            if(command==73)previewSavedEq[values[0]]=sound
            if(command==24 && values[0]==1)previewSavedEq.clear()
            sound=when(command) {
                1 -> sound.apply(9,values).copy(values=sound.values+(72 to modified))
                2 -> previewSavedEq[values[0]]?.let { sound.copy(eq=it.eq,frequencies=it.frequencies,q=it.q,values=sound.values+(10 to values[0])+(72 to 0)) }
                    ?: sound.copy(values=sound.values+(10 to values[0])+(72 to 0),eq=defaults.keys.associateWith { sound.eqMaximum/2 },frequencies=defaults,q=defaults.keys.associateWith { DspEq.defaultQ(sound.values[1]) })
                3 -> sound.apply(8,values)
                6 -> sound.apply(12,values)
                7 -> sound.apply(13,values)
                25 -> sound.apply(27,values)
                15 -> sound.apply(18,values).copy(values=sound.values+(72 to modified))
                16 -> sound.apply(20,values).copy(values=sound.values+(72 to modified))
                24 -> if(values[0]==1)sound.copy(eq=defaults.keys.associateWith { 10 },frequencies=defaults,q=defaults.keys.associateWith { DspEq.defaultQ(sound.values[1]) },values=sound.values+(10 to 1)+(72 to 0)) else DspEffects.previewReset(sound,values[0])
                26 -> sound.apply(28,values)
                27 -> sound.apply(29,values)
                28 -> sound.apply(30,values)
                29 -> sound.apply(31,values)
                30 -> sound.apply(32,values)
                32 -> sound.apply(34,values)
                56,63,64,65 -> sound.apply(command,values)
                73 -> sound.copy(values=sound.values+(10 to values[0])+(72 to 0))
                else -> sound.apply(when(command) {5->11;8->4;9->14;10->15;11->16;23->26;else->command},values)
            }
            if(command in listOf(1,15,16)) {
                if(sound.values[74]==0 && !editedCustom) {
                    sound=sound.copy(values=sound.values+(10 to 0)+(72 to 0));previewSavedEq[0]=sound
                } else if(editedCustom)previewSavedEq[sound.values[10]!!]=sound
            }
            notifyChanged()
        } else audio.send(command,values,allowed={ sound.connected && dspRevision==revision &&
            when(command) { 23 -> DspSubwoofer.levelValid(sound,values);7 -> DspSubwoofer.amplifierValid(sound,values);25 -> DspSubwoofer.valid(sound,values);15,16,73 -> DspEq.valid(sound,command,values);24 -> DspEq.valid(sound,command,values) || DspEffects.valid(sound,command,values);
                26,27,28,29,30,32,56,63,64,65 -> DspEffects.valid(sound,command,values);6 -> sound.sourceWriteAllowed(values[0],values[1]);2 -> values[0] in 0..8 || values[0] in DspEq.slots(sound);else -> true } })
        return true
    }
    fun brightness(command:Int,value:Int) {
        if(!displayConnected || command !in 10..12 || value !in 1..100) return
        if(EmulatorPreview.enabled) { display=display+((command+21) to value); if(command==11 && display[4]==0 || command==12 && display[4]==1)display=display+(31 to value); notifyChanged() }
        else system.send(command,intArrayOf(value))
    }
    /** Command submission is not confirmation: callback 3 reports actual panel blanking. */
    fun screenOff():Boolean=panelCommand(true)
    fun screenOn():Boolean=panelCommand(false)
    private fun panelCommand(off:Boolean):Boolean {
        if(!displayConnected)return false
        if(EmulatorPreview.enabled) { display=display+(3 to if(off)1 else 0); notifyChanged() }
        else system.send(16,intArrayOf(if(off)1 else 0))
        return true
    }
    companion object {
        @Volatile private var instance:HeadunitRepository?=null
        fun get(context:Context)=instance ?: synchronized(this) { instance ?: HeadunitRepository(context.applicationContext).also { instance=it } }
    }
}
