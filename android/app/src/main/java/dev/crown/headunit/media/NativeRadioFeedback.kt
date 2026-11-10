package dev.crown.headunit.media

/** Exact factory command keys; configured search options are separate from reception events. */
object NativeRadioFeedback {
    fun text(state:RadioState,ps:ByteArray?,text:ByteArray?,textSize:Int?):RadioState {
        fun decode(bytes:ByteArray?)=bytes?.takeIf { it.size<=256 }?.let { String(it,Charsets.US_ASCII).trim('\u0000',' ') }.orEmpty()
        if(state.fm!=true || state.values[15]!=1)return state.copy(station="",text="")
        // Factory treats TextSize=0 as no text; it decodes the returned byte array, not TextSize bytes.
        return state.copy(station=decode(ps),text=if(textSize!=null && textSize>0)decode(text) else "")
    }
    fun settings(state:RadioState,read:(String)->Int?):RadioState {
        var result=state
        for((key,code) in listOf("AFconfig" to 6,"TAconfig" to 9,"PTYconfig" to 5))
            read(key)?.let { result=result.apply(code,intArrayOf(it),null) }
        return result
    }
    fun reception(state:RadioState,stereo:Int?,read:(String)->Int?):RadioState = state.copy(
        receivedStereo=if(state.fm==true)stereo?.takeIf { it in 0..1 }?.let { it==1 } else null,
        trafficProgramme=read("TPstate")?.takeIf { it in 0..1 }?.let { it==1 },
        trafficAnnouncement=read("TAstate")?.takeIf { it in 0..1 }?.let { it==1 },
        receivedProgrammeType=read("PTYstate")?.takeIf { it in 0..31 })
}
