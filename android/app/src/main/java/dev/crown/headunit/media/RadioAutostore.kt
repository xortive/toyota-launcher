package dev.crown.headunit.media

enum class RadioScanOrder { STRENGTH, FREQUENCY }
data class RadioRange(val minimum:Int,val maximum:Int,val step:Int) {
    fun accepts(frequency:Int)=step>0 && frequency in minimum..maximum && (frequency-minimum)%step==0
}
data class RadioScanStation(val frequency:Int,val strength:Int)
data class RadioAutostorePlan(val selected:List<RadioScanStation>,val presets:Map<Int,Int>)

object RadioAutostore {
    /** Factory command 33: nonzero results (including unsupported -1) use the legacy format. */
    fun decode(fm:Boolean,formatStatus:Int,frequencies:ShortArray,strengths:ShortArray,range:RadioRange):List<RadioScanStation> {
        require(frequencies.size==strengths.size) { "Scan frequencies and strengths have different lengths" }
        return frequencies.indices.mapNotNull { i ->
            val native=frequencies[i].toInt() and 65535
            val frequency=if(fm && (formatStatus!=0 || native<6400))native*10 else native
            if(range.accepts(frequency))RadioScanStation(frequency,strengths[i].toInt()) else null
        }.groupBy { it.frequency }.values.map { group -> group.maxBy { it.strength } }
    }
    fun select(stations:List<RadioScanStation>,capacity:Int,order:RadioScanOrder):List<RadioScanStation> {
        require(capacity in 1..18)
        val sorted=if(order==RadioScanOrder.FREQUENCY)stations.sortedBy { it.frequency }
            else stations.sortedWith(compareByDescending<RadioScanStation> { it.strength }.thenBy { it.frequency })
        return sorted.take(capacity)
    }
    fun plan(stations:List<RadioScanStation>,slots:List<Int>,range:RadioRange,order:RadioScanOrder):RadioAutostorePlan? {
        require(slots.isNotEmpty() && slots.size<=18 && slots.distinct().size==slots.size)
        require(slots.all { it in 0..11 || it in 65536..65553 })
        require(stations.all { range.accepts(it.frequency) })
        val selected=select(stations,slots.size,order)
        if(selected.isEmpty())return null
        return RadioAutostorePlan(selected,slots.mapIndexed { i,key -> key to (selected.getOrNull(i)?.frequency ?: range.minimum) }.toMap())
    }
    /** Only banks sharing the scanned range are replaced; OIRT FM1 must not overwrite FM2/FM3. */
    fun slots(fm:Boolean,region:Int?,ranges:IntArray,range:RadioRange):List<Int> {
        if(ranges.size<9)return emptyList()
        return (0 until if(fm)3 else 2).flatMap { bank ->
            val offset=if(!fm)3 else if(region==3 && bank==0)6 else 0
            val bankRange=RadioRange(ranges[offset+1],ranges[offset],ranges[offset+2])
            if(bankRange!=range)emptyList() else (0..5).map { (if(fm)65536 else 0)+bank*6+it }
        }
    }
}

/** Validates the actual selected source and snapshot again before replacing persistent presets. */
class RadioScanLease(val epoch:Int,val band:Int,val range:RadioRange,val region:Int?=null) {
    fun current(nowEpoch:Int,nowBand:Int?,nowRange:RadioRange?,active:Boolean,nowRegion:Int?=region)=
        active && epoch==nowEpoch && band==nowBand && range==nowRange && region==nowRegion
}
