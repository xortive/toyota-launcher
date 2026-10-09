package dev.crown.headunit.headunit

import android.content.Context
import dev.crown.headunit.media.FytModule
import dev.crown.headunit.EmulatorPreview

class HeadunitRepository private constructor(context:Context) {
    var sound=HeadunitState(); private set
    var display=emptyMap<Int,Int>(); private set
    var displayConnected=false; private set
    private val observers=mutableSetOf<()->Unit>()
    private val events=mutableSetOf<(Int)->Unit>()
    private val audio=FytModule(context,4,listOf(1,2,3,4,8,9,10,11,12,14,15,16,18,25,26,27,38),{ code,ints,_->
        sound=sound.apply(code,ints); notifyChanged(); events.toList().forEach { it(code) }
    },{ connected -> sound=if(connected)sound.copy(connected=true) else HeadunitState(); notifyChanged() })
    private val system=FytModule(context,0,listOf(3,4,31,32,33),{ code,ints,_->
        ints?.firstOrNull()?.let { display=display+(code to it) }; notifyChanged()
    },{ connected -> displayConnected=connected; if(!connected)display=emptyMap(); notifyChanged() })
    init {
        if(EmulatorPreview.enabled) {
            sound=HeadunitState(connected=true,values=mapOf(1 to 11,2 to 18,3 to 0,4 to 1,10 to 0,11 to 0,14 to 1,15 to 10,16 to 12,26 to 5,38 to 1),
                eq=mapOf(0 to 10,1 to 10,2 to 10,3 to 10,4 to 10,5 to 10,6 to 10),
                frequencies=mapOf(0 to 63,1 to 160,2 to 400,3 to 1000,4 to 2500,5 to 6300,6 to 16000),
                sources=mapOf(0 to 5,2 to 5,3 to 5,6 to 5,7 to 5),balance=8,fade=8,subLowPass=80)
            displayConnected=true; display=mapOf(4 to 0,31 to 65,32 to 65,33 to 35)
        } else { audio.start(); system.start() }
    }
    fun observe(observer:()->Unit) { observers.add(observer); observer() }
    fun unobserve(observer:()->Unit) { observers.remove(observer) }
    fun observeEvents(observer:(Int)->Unit) { events.add(observer) }
    fun unobserveEvents(observer:(Int)->Unit) { events.remove(observer) }
    private fun notifyChanged() { observers.toList().forEach { it() } }
    fun volumeStep(up:Boolean) {
        if(!sound.connected || sound.volume==null) return
        if(EmulatorPreview.enabled) { sound=sound.apply(2,intArrayOf((sound.volume!!+if(up)1 else -1).coerceIn(0,36))); notifyChanged(); events.toList().forEach { it(2) } }
        else audio.send(0,intArrayOf(if(up)-1 else -2))
    }
    fun mute() {
        if(!sound.connected || sound.muted==null) return
        if(EmulatorPreview.enabled) { sound=sound.apply(3,intArrayOf(if(sound.muted==true)0 else 1)); notifyChanged(); events.toList().forEach { it(3) } }
        else audio.send(0,intArrayOf(-5))
    }
    /** Stock VOL_HIDE_UI only dismisses its popup; it does not alter volume or mute. */
    fun hideStockVolume() { if(sound.connected) audio.send(0,intArrayOf(-7)) }
    fun audio(command:Int,vararg values:Int) {
        if(!sound.connected) return
        val valid=when(command) {
            1 -> values.size==2 && sound.eqValue(values[0],values[1])!=null
            2 -> values.size==1 && values[0] in 0..8
            3 -> values.size==2 && values.all { it in 0..16 }
            5,8,9,36 -> values.size==1 && values[0] in 0..1
            6 -> values.size==2 && values[0] in 0..47 && values[1] in 0..20
            10,11 -> values.size==1 && values[0] in 0..20
            23 -> values.size==1 && values[0] in 0..10
            25 -> values.size==2 && values[0]==0 && values[1] in 0..250 && sound.values[1]==11
            else -> false
        }
        if(!valid) return
        if(EmulatorPreview.enabled) {
            sound=when(command) {
                1 -> sound.apply(9,values).copy(values=sound.values+(10 to 0))
                2 -> sound.copy(values=sound.values+(10 to values[0]),eq=sound.bands.associateWith { sound.eqMaximum/2 })
                3 -> sound.apply(8,values)
                6 -> sound.apply(12,values)
                25 -> sound.apply(27,values)
                else -> sound.apply(when(command) {5->11;8->4;9->14;10->15;11->16;23->26;36->38;else->command},values)
            }
            notifyChanged()
        } else audio.send(command,values)
    }
    fun brightness(command:Int,value:Int) {
        if(!displayConnected || command !in 10..12 || value !in 1..100) return
        if(EmulatorPreview.enabled) { display=display+((command+21) to value); if(command==11 && display[4]==0 || command==12 && display[4]==1)display=display+(31 to value); notifyChanged() }
        else system.send(command,intArrayOf(value))
    }
    fun screenOff() { if(displayConnected) system.send(16,intArrayOf(1)) }
    fun screenOn() { if(displayConnected) system.send(16,intArrayOf(0)) }
    companion object {
        @Volatile private var instance:HeadunitRepository?=null
        fun get(context:Context)=instance ?: synchronized(this) { instance ?: HeadunitRepository(context.applicationContext).also { instance=it } }
    }
}
