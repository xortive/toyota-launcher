package dev.crown.headunit.headunit

/** Captured applied EQ paths. Newer DU561 profiles expose Q without echo-only frequency edits; slots require reported capabilities. */
object DspEq {
    val centers=listOf(20,24,29,36,45,53,65,80,100,120,140,170,210,260,320,390,470,570,700,850,1000,1300,1600,1900,2300,2800,3400,4100,5000,6100,7500,9000,11000,14000,17000,20000)
    val fcStandardCenters=listOf(20,24,29,36,44,54,66,81,100,125,152,183,220,270,350,440,545,680,850,1050,1360,1770,2200,2750,3420,4270,5370,6550,8130,9750,11350,13000,14630,16290,18100,20000)
    val norStandardCenters=listOf(20,24,29,36,44,54,66,81,100,120,140,170,210,260,320,390,470,570,700,850,1000,1260,1540,1900,2300,2800,3400,4100,5000,6100,7500,9000,11000,14000,17000,20000)
    fun defaultCenters(chip:Int?)=when(chip) {14,16->fcStandardCenters;15->norStandardCenters;else->centers}
    fun defaultQ(chip:Int?)=when(chip) {14->50;15->32;16->47;else->40}
    fun supported(s:HeadunitState)=s.connected && s.values[1] in setOf(11,12,13,14,15,16,17,18) && s.bands.isNotEmpty()
    fun editable(s:HeadunitState,band:Int)=supported(s) && band in 0..35 && band in s.bands && s.eq[band]!=null && s.frequencies[band] in 20..20000 && s.q[band] in 7..80
    fun frequencies(s:HeadunitState,band:Int)=if(editable(s,band) && s.values[1] in setOf(11,12,13,14,15,16))(centers+listOfNotNull(s.frequencies[band])).distinct().sorted() else emptyList()
    fun q(value:String):Int?=runCatching { value.trim().toBigDecimal().multiply(10.toBigDecimal()).intValueExact() }.getOrNull()?.takeIf { it in 7..80 }
    fun slots(s:HeadunitState)=if(!supported(s) || s.values[74] !in 0..1)emptyList() else if(s.values[74]==1)listOf(0,9,10,11,12,13) else listOf(0)
    fun isCustomSlot(slot:Int?)=slot==0 || slot in 9..13
    fun saveSlots(s:HeadunitState)=if(s.values[74]==0 || s.values[72]==1)slots(s) else emptyList()
    fun valid(s:HeadunitState,command:Int,values:IntArray):Boolean=when(command) {
        15 -> values.size==2 && editable(s,values[0]) && values[1] in frequencies(s,values[0])
        16 -> values.size==2 && editable(s,values[0]) && values[1] in 7..80
        24 -> supported(s) && values.contentEquals(intArrayOf(1)) && s.values[10]!=null
        73 -> values.size==1 && values[0] in saveSlots(s)
        else -> false
    }
    fun slotName(slot:Int)=if(slot==0)"Custom" else "Custom ${slot-7}"
}
