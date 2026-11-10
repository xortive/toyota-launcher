package dev.crown.headunit.headunit

/** FYT module 4 values, distinct from the Toyota amplifier's module 7 values. */
data class HeadunitState(val connected:Boolean=false,val values:Map<Int,Int> = emptyMap(),
    val eq:Map<Int,Int> = emptyMap(),val frequencies:Map<Int,Int> = emptyMap(),val sources:Map<Int,Int> = emptyMap(),
    val balance:Int?=null,val fade:Int?=null,val subLowPass:Int?=null,val maximumVolume:Int?=null,val q:Map<Int,Int> = emptyMap(),
    val filters:Map<Int,Int> = emptyMap(),val bassGain:Map<Int,Int> = emptyMap(),val bassFrequency:Map<Int,Int> = emptyMap(),
    val delays:Map<Int,Int> = emptyMap(),val enhancement:Map<Int,Int> = emptyMap(),val filterTypes:Map<Int,Int> = emptyMap(),val subFilters:Map<Int,Int> = emptyMap(),val surroundPosition:Pair<Int,Int>?=null) {
    val knownVolumeMaximum get()=maximumVolume?.takeIf { it in listOf(31,36,40) }
    val volume get()=values[2]?.takeIf { it in 0..(knownVolumeMaximum ?: 40) }
    val muted get()=values[3]?.takeIf { it in 0..1 }?.let { it!=0 }
    /** Unknown exact maximum: relative writes delegate clamping to FYT; 40 is the recovered ceiling. */
    fun volumeStepAllowed(up:Boolean)=connected && volume?.let { if(up)it<(knownVolumeMaximum ?: 40) else it>0 }==true
    fun volumeStepCommand(up:Boolean)=if(volumeStepAllowed(up))dev.crown.headunit.model.FytCommand(0,intArrayOf(if(up)-1 else -2)) else null
    val eqMaximum get()=if(values[1] in listOf(10,11,12,13,14,15,16,17,18))20 else 24
    val knownSourceMaximum get()=if(values[1]==11)10 else null
    val sourceWriteMaximum get()=knownSourceMaximum ?: 20
    /** The service stores/echoes up to 20; C7604's coefficient path clamps to 10. Preserve the raw report separately. */
    fun sourceValue(index:Int)=sources[index]?.coerceAtMost(sourceWriteMaximum)
    fun sourceWriteAllowed(index:Int,value:Int)=connected && index in sources && value in 0..sourceWriteMaximum
    // Only bands that have an actual frequency callback are offered, excluding unused slots.
    val bands get()=frequencies.filter { it.value>0 && it.key in 0..47 }.keys.sorted()
    fun apply(code:Int,ints:IntArray?):HeadunitState {
        val n=ints?.firstOrNull() ?: return this
        return when(code) {
            1 -> if(n!=values[1])copy(values=mapOf(1 to n),eq=emptyMap(),frequencies=emptyMap(),q=emptyMap(),sources=emptyMap(),balance=null,fade=null,subLowPass=null,maximumVolume=null,
                filters=emptyMap(),bassGain=emptyMap(),bassFrequency=emptyMap(),delays=emptyMap(),enhancement=emptyMap(),filterTypes=emptyMap(),subFilters=emptyMap(),surroundPosition=null) else this
            29,30,31,34,56,63 -> DspEffects.feedback(this,code,ints)
            70 -> if(values[1]==13)copy(surroundPosition=if(ints.size==2 && ints.all {it in 0..100})ints[0] to ints[1] else null) else this
            8 -> if(ints.size>=2 && n in 0..16 && ints[1] in 0..16) copy(balance=n,fade=ints[1]) else this
            9 -> if(ints.size>=2 && n in 0..47 && ints[1] in 0..eqMaximum) copy(eq=eq+(n to ints[1])) else this
            18 -> if(ints.size>=2 && n in 0..47 && ints[1]>0) copy(frequencies=frequencies+(n to ints[1])) else this
            20 -> if(ints.size>=2 && n in 0..47 && ints[1] in 0..1000)copy(q=q+(n to ints[1])) else this
            37 -> if(n!=values[37])copy(values=values+(37 to n),eq=emptyMap(),frequencies=emptyMap(),q=emptyMap()) else this
            12 -> if(ints.size>=2 && n in 0..47 && ints[1] in 0..20) copy(sources=sources+(n to ints[1])) else this
            27 -> DspSubwoofer.feedback(this,ints)
            else -> copy(values=values+(code to n))
        }
    }
    fun eqValue(index:Int,value:Int)=value.takeIf { index in bands && it in 0..eqMaximum }
}

class VolumeChanges {
    private var previous:Pair<Int?,Boolean?>?=null
    fun baseline(state:HeadunitState) { previous=state.volume to state.muted }
    fun changed(state:HeadunitState):Boolean {
        val next=state.volume to state.muted
        val old=previous; previous=next
        return old!=null && state.connected && next.first!=null && old.first!=null && next!=old
    }
}
