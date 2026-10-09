package dev.crown.headunit.model

data class PhoneState(val phase:Int?=null,val number:String?=null,val elapsedMillis:Int=0,val hfp:Int?=null,val muted:Boolean?=null) {
    val active get()=phase in listOf(3,4,5,7)
    val ringing get()=phase==4
    val label get()=when(phase) { 3->"CALLING"; 4->"INCOMING CALL"; 5->"PHONE CALL"; 7->"CONFERENCE CALL"; else->"PHONE" }
    fun apply(code:Int,ints:IntArray?,strings:Array<String>?):PhoneState=when(code) {
        8->copy(number=strings?.lastOrNull()?.takeIf { it.isNotBlank() })
        9->copy(phase=ints?.firstOrNull()?.takeIf { it in 0..7 },elapsedMillis=if(ints?.firstOrNull()==5) elapsedMillis else 0)
        12->copy(elapsedMillis=(ints?.firstOrNull() ?: 0).coerceAtLeast(0))
        18->copy(hfp=ints?.firstOrNull()?.takeIf { it in 0..1 })
        42->copy(muted=when(ints?.firstOrNull()){0->false;1->true;else->null})
        else->this
    }
}
enum class PhoneAction { ANSWER, END, AUDIO, MUTE }
fun PhoneState.command(action:PhoneAction):FytCommand? {
    if(!active) return null
    return when(action) {
        PhoneAction.ANSWER->if(ringing) FytCommand(9,intArrayOf()) else null
        PhoneAction.END->FytCommand(10,intArrayOf())
        PhoneAction.AUDIO->FytCommand(14,intArrayOf(2))
        PhoneAction.MUTE->if(muted!=null) FytCommand(42,intArrayOf()) else null
    }
}
