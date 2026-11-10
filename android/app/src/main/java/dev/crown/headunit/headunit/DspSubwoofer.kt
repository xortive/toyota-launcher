package dev.crown.headunit.headunit

/** Captured subwoofer cutoff contracts; face IDs and units differ from the speaker filters. */
object DspSubwoofer {
    fun level(s:HeadunitState)=s.values[26]?.takeIf {s.connected && it in 0..10}
    fun levelValid(s:HeadunitState,v:IntArray)=v.size==1 && v[0] in 0..10 && level(s)!=null
    fun amplifier(s:HeadunitState)=s.values[13]?.takeIf {s.connected && it in 0..1}
    fun amplifierValid(s:HeadunitState,v:IntArray)=v.size==1 && v[0] in 0..1 && amplifier(s)!=null
    fun range(chip:Int?,face:Int):IntRange?=when(chip) {
        11 -> if(face==0)0..250 else null
        12 -> if(face==0)20..250 else null
        13 -> when(face) {0->20..250;256->20..200;else->null}
        else -> null
    }
    fun value(s:HeadunitState,chip:Int,face:Int)=s.subFilters[face]?.takeIf {s.connected && s.values[1]==chip && it in (range(chip,face) ?: IntRange.EMPTY)}
    fun valid(s:HeadunitState,v:IntArray)=s.connected && v.size==2 && range(s.values[1],v[0])?.let {v[1] in it && s.subFilters[v[0]] in it}==true
    fun feedback(s:HeadunitState,v:IntArray):HeadunitState {
        // The retained service also uses scalar callback 27 for HIGH_FREQ_LIMITE.
        if(v.size==1 && v[0] in 0..1)return s
        val face=v.firstOrNull() ?: return s;val raw=v.getOrNull(1)
        val range=range(s.values[1],face) ?: if(s.values[1]==null && face==0)0..250 else return s
        val next=if(raw in range)s.subFilters+(face to raw!!) else s.subFilters-face
        return s.copy(subFilters=next,subLowPass=if(face==0 && s.values[1]!=13)raw?.takeIf {it in range} else s.subLowPass)
    }
}
