package dev.crown.headunit.projection

/** A missing service is not an affirmative idle reply. Never flatten access failures to idle. */
sealed interface StartupReceiverOwnership {
    data object Missing:StartupReceiverOwnership
    data object Idle:StartupReceiverOwnership
    data class Active(val state:Int):StartupReceiverOwnership
    data class Unknown(val message:String):StartupReceiverOwnership

    companion object {
        fun <T:AutoCloseable> probe(find:()->T?,state:(T)->Int):StartupReceiverOwnership = try {
            val receiver=find()
            if(receiver==null) Missing else receiver.use {
                when(val value=state(it)) {
                    0 -> Idle
                    in 1..4 -> Active(value)
                    else -> Unknown("Native receiver returned an unrecognized state ($value)")
                }
            }
        } catch(failure:Exception) {
            Unknown("Native receiver ownership query failed (${receiverRootCause(failure).javaClass.simpleName}); verify receiver access before recovery")
        }
    }
}

/** Owns startup's terminal decision. Late lookup/cleanup callbacks cannot resume a retired service. */
class StartupRecoveryGate(private val active:()->Boolean) {
    private var finished=false
    val pending get()=!finished && active()
    fun finish():Boolean {
        if(!pending)return false
        finished=true
        return true
    }
}
