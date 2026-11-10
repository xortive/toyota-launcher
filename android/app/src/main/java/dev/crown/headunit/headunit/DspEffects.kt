package dev.crown.headunit.headunit

/** Captured C7604 effects and DU561/C7738 filters. Face IDs and raw ranges are not interchangeable with amplifier channels. */
object DspEffects {
    val filters=linkedMapOf(65552 to "Front high-pass",131088 to "Rear high-pass",65568 to "Front low-pass",131104 to "Rear low-pass")
    val filterTypeNames=linkedMapOf(0 to "Butterworth",2 to "Bessel",3 to "Nink")
    val filterTypeFaces=linkedMapOf(16 to "High-pass type",0 to "Low-pass type")
    fun filterType(s:HeadunitState,face:Int)=s.filterTypes[face]?.takeIf { s.connected && s.values[1] in setOf(12,13) && face in filterTypeFaces && it in filterTypeNames }
    val bassFaces=linkedMapOf(65536 to "Front",131072 to "Rear")
    fun bassFaces(s:HeadunitState)=when(s.values[1]) {11,13->bassFaces.keys.toList();12->listOf(65536);else->emptyList()}
    fun bassFrequencyRange(s:HeadunitState)=if(s.values[1]==12)30..300 else bassFrequencies.indices
    fun bassMaximum(s:HeadunitState)=if(s.values[1]==12)10 else 12
    fun bassFrequencyLabel(s:HeadunitState,raw:Int)=if(s.values[1]==12) { if(raw==30)"Off" else "$raw Hz" } else if(raw==0)"Off" else "${bassFrequencies[raw]} Hz"
    fun bassLevel(s:HeadunitState,face:Int)=s.bassGain[face]?.coerceAtMost(bassMaximum(s))
    fun bassEnabled(s:HeadunitState)=s.values[28]?.takeIf { s.connected && s.values[1]==12 && it in 0..1 }
    fun stereoWidening(s:HeadunitState)=s.values[64]?.takeIf {s.connected && s.values[1]==12 && it in 0..1}
    fun spatialLevel(s:HeadunitState)=s.values[65]?.takeIf {s.connected && s.values[1]==12 && it in 0..10}
    val channels=linkedMapOf(69632 to "Front left",73728 to "Front right",135168 to "Rear left",139264 to "Rear right")
    fun delayFaces(s:HeadunitState)=when(s.values[1]) {11->channels.keys.toList();13->channels.keys.toList()+listOf(65536,131072);else->emptyList()}
    fun delayEnabled(s:HeadunitState)=when(s.values[1]) {11->enabled(s,64);13->s.values[32]?.takeIf {s.connected && it in 0..1};else->null}
    fun delayValue(s:HeadunitState,face:Int)=s.delays[face]?.takeIf {s.connected && face in delayFaces(s) && it in 0..100}
    val bassFrequencies=listOf(20,68,86,108,134,172,214,260)
    val crossoverFrequencies=listOf(100,150,200,250,300,360,420,500,600,720,850,1000,1200,1400,1600,1800,2100,2500,3000,3500,4000)
    val enhancements=listOf("Total level","Low level","High level","Mid level","Crossover frequency")
    fun supported(s:HeadunitState)=s.connected && s.values[1] in setOf(11,12,13)
    fun filterFaces(s:HeadunitState)=when(s.values[1]) {
        11,13 -> filters.keys.toList()
        12 -> listOf(65552,65568)
        else -> emptyList()
    }
    fun enabled(s:HeadunitState,code:Int):Int?=if(supported(s) && s.values[1]==11)s.values[code]?.takeIf { it in 0..1 } else null
    fun filterRange(face:Int)=if(face in listOf(65552,131088))20..250 else 30..200
    fun filterLabel(face:Int,raw:Int)=if(face in listOf(65552,131088)) { if(raw==20)"Full" else "$raw Hz" } else if(raw==200)"Full" else "${raw*100} Hz"
    fun delayLabel(raw:Int)=String.format(java.util.Locale.US,"%.2f ms",raw*8/100.0)
    fun valid(s:HeadunitState,command:Int,v:IntArray):Boolean {
        if(!supported(s))return false
        if(s.values[1]!=11 && command !in setOf(26,27,28,29,30,32,56,64,65) && !(command==24 && v.size==1 && v[0] in setOf(3,4,5)))return false
        return when(command) {
            26 -> v.size==1 && v[0] in 0..1 && bassEnabled(s)!=null
            27 -> v.size==2 && v[0] in bassFaces(s) && s.bassGain[v[0]] in 0..12 && s.bassFrequency[v[0]] in bassFrequencyRange(s) && v[1] in 0..bassMaximum(s)
            28 -> v.size==2 && v[0] in bassFaces(s) && s.bassGain[v[0]] in 0..12 && s.bassFrequency[v[0]] in bassFrequencyRange(s) && v[1] in bassFrequencyRange(s)
            29 -> v.size==2 && v[0] in filterFaces(s) && s.filters[v[0]]!=null && v[1] in filterRange(v[0])
            56 -> v.size==2 && filterType(s,v[0])!=null && v[1] in filterTypeNames && filterFaces(s).all { it in s.filters }
            30 -> v.size==1 && v[0] in 0..1 && (enabled(s,32)!=null || (s.values[1]==13 && delayEnabled(s)!=null))
            32 -> v.size==2 && v[0] in delayFaces(s) && delayValue(s,v[0])!=null && delayEnabled(s)==1 && v[1] in 0..100
            63 -> v.size==2 && v[0] in enhancements.indices && s.enhancement[v[0]]!=null && enabled(s,32)==1 && v[1] in 0..20
            64 -> v.size==1 && v[0] in 0..1 && (enabled(s,64)!=null || stereoWidening(s)!=null)
            65 -> v.size==1 && v[0] in 0..10 && spatialLevel(s)!=null
            24 -> v.size==1 && when(v[0]) {
                3 -> delayEnabled(s)!=null && delayFaces(s).all {delayValue(s,it)!=null} && (s.values[1]!=13 || s.surroundPosition!=null)
                4 -> bassFaces(s).isNotEmpty() && bassFaces(s).all { s.bassGain[it] in 0..12 && s.bassFrequency[it] in bassFrequencyRange(s) }
                5 -> filterFaces(s).isNotEmpty() && filterFaces(s).all { it in s.filters }
                6 -> enabled(s,32)!=null && enhancements.indices.all { it in s.enhancement }
                else -> false
            }
            else -> false
        }
    }
    fun feedback(s:HeadunitState,code:Int,v:IntArray):HeadunitState {
        val face=v.firstOrNull() ?: return s;val raw=v.getOrNull(1)
        if(code==56)return if(s.values[1] in setOf(12,13) && face in filterTypeFaces)
            s.copy(filterTypes=if(raw in filterTypeNames)s.filterTypes+(face to raw!!) else s.filterTypes-face) else s
        if(s.values[1] in setOf(12,13) && code !in setOf(29,30,31,34))return s
        fun next(map:Map<Int,Int>,range:IntRange)=if(raw!=null && raw in range)map+(face to raw) else map-face
        return when(code) {
            29 -> if(face in bassFaces(s))s.copy(bassGain=next(s.bassGain,0..12)) else s
            30 -> if(face in bassFaces(s))s.copy(bassFrequency=next(s.bassFrequency,bassFrequencyRange(s))) else s
            31 -> if(face in filters)s.copy(filters=next(s.filters,filterRange(face))) else s
            34 -> if(face in delayFaces(s))s.copy(delays=next(s.delays,0..100)) else s
            63 -> if(face in enhancements.indices)s.copy(enhancement=next(s.enhancement,0..20)) else s
            else -> s
        }
    }
    /** Synthetic preview only. Production reset state comes from the retained service callbacks. */
    fun previewReset(s:HeadunitState,kind:Int)=when(kind) {
        3 -> if(s.values[1]==13)s.copy(delays=channels.keys.zip(listOf(25,12,12,0)).toMap()+mapOf(65536 to 0,131072 to 0),surroundPosition=25 to 25)
            else s.copy(delays=channels.keys.zip(listOf(25,12,12,0)).toMap(),values=s.values+(64 to 1))
        4 -> s.copy(bassGain=bassFaces(s).associateWith { 0 },bassFrequency=bassFaces(s).associateWith { if(s.values[1]==12)30 else 0 },
            values=if(s.values[1]==12)(s.values-26)+(28 to 0)+(64 to 0)+(65 to 0) else s.values,
            subLowPass=if(s.values[1]==12)200 else s.subLowPass,
            subFilters=if(s.values[1]==12)s.subFilters+(0 to 200) else s.subFilters)
        5 -> s.copy(filters=s.filters+filterFaces(s).associateWith { if(it in listOf(65552,131088))20 else 200 },
            filterTypes=if(s.values[1] in setOf(12,13))filterTypeFaces.keys.associateWith { 0 } else s.filterTypes)
        6 -> s.copy(enhancement=enhancements.indices.zip(listOf(0,17,17,10,4)).toMap(),values=s.values+(32 to 0))
        else -> s
    }
}
