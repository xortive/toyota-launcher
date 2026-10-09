package dev.crown.headunit.headunit

/** FYT module 4 values, distinct from the Toyota amplifier's module 7 values. */
data class HeadunitState(val connected:Boolean=false,val values:Map<Int,Int> = emptyMap(),
    val eq:Map<Int,Int> = emptyMap(),val frequencies:Map<Int,Int> = emptyMap(),val sources:Map<Int,Int> = emptyMap(),
    val balance:Int?=null,val fade:Int?=null,val subLowPass:Int?=null) {
    val volume get()=values[2]?.takeIf { it in 0..36 }
    val muted get()=values[3]?.let { it!=0 }
    val eqMaximum get()=if(values[1] in listOf(11,12,13))20 else 24
    // Only bands that have an actual frequency callback are offered, excluding unused slots.
    val bands get()=frequencies.filter { it.value>0 && it.key in 0..47 }.keys.sorted()
    fun apply(code:Int,ints:IntArray?):HeadunitState {
        val n=ints?.firstOrNull() ?: return this
        return when(code) {
            8 -> if(ints.size>=2 && n in 0..16 && ints[1] in 0..16) copy(balance=n,fade=ints[1]) else this
            9 -> if(ints.size>=2 && n in 0..47 && ints[1] in 0..eqMaximum) copy(eq=eq+(n to ints[1])) else this
            18 -> if(ints.size>=2 && n in 0..47 && ints[1]>0) copy(frequencies=frequencies+(n to ints[1])) else this
            12 -> if(ints.size>=2 && n in 0..47 && ints[1] in 0..20) copy(sources=sources+(n to ints[1])) else this
            27 -> if(ints.size>=2 && n==0 && ints[1] in 0..250) copy(subLowPass=ints[1]) else this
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
