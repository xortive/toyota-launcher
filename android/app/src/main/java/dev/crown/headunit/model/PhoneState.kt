package dev.crown.headunit.model

/** Callback 8: [waiting/held, current], or [current]. Phase 6 is pairing, not a call. */
data class PhoneState(val phase:Int?=null,val number:String?=null,val elapsedMillis:Int=0,val hfp:Int?=null,val muted:Boolean?=null,
    val otherNumber:String?=null,val multiCall:Boolean=false,val callerName:String?=null,val otherCallerName:String?=null,
    val rawPhase:Int?=phase,val uncertainCall:Boolean=false,val unknownNumbers:Boolean=false) {
    val active get()=phase in listOf(3,4,5,7) || uncertainCall
    val ringing get()=phase==4
    val conference get()=phase==7
    val multiple get()=multiCall && !conference
    val currentCaller get()=callerName ?: number ?: "Unknown caller"
    val otherCaller get()=otherCallerName ?: otherNumber ?: "Unknown caller"
    val label get()=when { uncertainCall || unknownNumbers || rawPhase?.let { it !in 0..7 }==true->"CALL STATE UNKNOWN"; ringing && multiple->"CALL WAITING"; multiple->"CURRENT / HELD CALLS"; else->when(phase) { 3->"CALLING"; 4->"INCOMING CALL"; 5->"PHONE CALL"; 7->"CONFERENCE CALL"; else->"PHONE" } }
    fun apply(code:Int,ints:IntArray?,strings:Array<out String?>?):PhoneState=when(code) {
        8->if(phase==0 || strings.isNullOrEmpty()) this else when(strings.size) {
            1->copy(number=strings[0]?.takeIf { it.isNotBlank() }?.take(64),otherNumber=null,multiCall=false,callerName=null,otherCallerName=null,unknownNumbers=false)
            2->copy(number=strings[1]?.takeIf { it.isNotBlank() }?.take(64),otherNumber=strings[0]?.takeIf { it.isNotBlank() }?.take(64),multiCall=true,callerName=null,otherCallerName=null,unknownNumbers=false)
            else->copy(unknownNumbers=true,number=null,otherNumber=null,multiCall=false,callerName=null,otherCallerName=null)
        }
        9->ints?.firstOrNull()?.let { value ->
            if(value !in 0..7) copy(phase=null,rawPhase=value,uncertainCall=active)
            else copy(phase=value,rawPhase=value,uncertainCall=false,elapsedMillis=if(value in listOf(4,5,7) && active)elapsedMillis else 0).let {
                if(value !in listOf(3,4,5,7))it.copy(number=null,otherNumber=null,multiCall=false,callerName=null,otherCallerName=null,unknownNumbers=false) else it
            }
        } ?: this
        12->if(active)copy(elapsedMillis=(ints?.firstOrNull() ?: elapsedMillis).coerceAtLeast(0)) else this
        18->copy(hfp=ints?.firstOrNull()?.takeIf { it in 0..1 })
        42->copy(muted=when(ints?.firstOrNull()){0->false;1->true;else->null})
        else->this
    }
    fun resolveCallers(contacts:List<Pair<String,String>>):PhoneState {
        fun name(number:String?):String? {
            val digits=number?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() } ?: return null
            return contacts.filter { it.second.filter(Char::isDigit)==digits }.map { it.first }.filter { it.isNotBlank() }.distinct().singleOrNull()
        }
        return copy(callerName=name(number),otherCallerName=name(otherNumber))
    }
}
enum class PhoneAction { ANSWER, END, AUDIO, MUTE, SWAP, MERGE, END_CURRENT, END_HELD }
fun PhoneState.dtmf(key:String):FytCommand? {
    if(phase !in listOf(5,7) || uncertainCall || unknownNumbers)return null
    val value=when(key) { "*"->13; "#"->14; else->key.singleOrNull()?.digitToIntOrNull()?.plus(2) ?: return null }
    return FytCommand(6,intArrayOf(value))
}
fun PhoneState.command(action:PhoneAction):FytCommand? {
    if(phase !in listOf(3,4,5,7) || uncertainCall || unknownNumbers)return null
    return when(action) {
        PhoneAction.ANSWER->if(ringing && !multiple) FytCommand(9,intArrayOf()) else null
        PhoneAction.END->if(!multiple) FytCommand(10,intArrayOf()) else null
        PhoneAction.AUDIO->FytCommand(14,intArrayOf(2))
        PhoneAction.MUTE->if(muted!=null) FytCommand(42,intArrayOf()) else null
        PhoneAction.SWAP->if(multiple && phase in listOf(3,4,5))FytCommand(32,intArrayOf()) else null
        PhoneAction.MERGE->if(multiple && phase in listOf(3,4,5))FytCommand(39,intArrayOf()) else null
        PhoneAction.END_CURRENT->if(multiple && phase in listOf(3,4,5))FytCommand(34,intArrayOf()) else null
        PhoneAction.END_HELD->if(multiple && phase in listOf(3,4,5))FytCommand(33,intArrayOf()) else null
    }
}
