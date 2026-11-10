package dev.crown.headunit.projection

enum class ReceiverAvailability { STOPPED, FINDING, WAITING, READY }
sealed interface ReceiverLivenessEvent {
    data object Start:ReceiverLivenessEvent
    data object Stop:ReceiverLivenessEvent
    data object Wake:ReceiverLivenessEvent
    data class Ready(val epoch:Long):ReceiverLivenessEvent
    data class Missing(val epoch:Long):ReceiverLivenessEvent
    data class Failed(val epoch:Long,val message:String):ReceiverLivenessEvent
    data class Died(val epoch:Long):ReceiverLivenessEvent
    data class Recheck(val epoch:Long):ReceiverLivenessEvent
}
sealed interface ReceiverLivenessEffect {
    data class Lookup(val epoch:Long):ReceiverLivenessEffect
    data class Schedule(val epoch:Long,val delayMs:Long):ReceiverLivenessEffect
    data class Issue(val message:String):ReceiverLivenessEffect
    data object Available:ReceiverLivenessEffect
    data object Lost:ReceiverLivenessEffect
    data object Cancel:ReceiverLivenessEffect
}
/** Receiver readiness outlives phone attempts. Only death/missing-service timers cause lookups. */
class ReceiverLiveness(private val effect:(ReceiverLivenessEffect)->Unit) {
    @Volatile var epoch=0L; private set
    @Volatile var availability=ReceiverAvailability.STOPPED; private set
    fun current(value:Long)=value==epoch && availability!=ReceiverAvailability.STOPPED
    private fun lookup() { availability=ReceiverAvailability.FINDING; effect(ReceiverLivenessEffect.Lookup(epoch)) }
    private fun waitFor(delay:Long) { availability=ReceiverAvailability.WAITING; effect(ReceiverLivenessEffect.Schedule(epoch,delay)) }
    fun accept(event:ReceiverLivenessEvent) {
        when(event) {
            ReceiverLivenessEvent.Start -> if(availability==ReceiverAvailability.STOPPED) { epoch++; lookup() }
            ReceiverLivenessEvent.Stop -> { epoch++; availability=ReceiverAvailability.STOPPED; effect(ReceiverLivenessEffect.Cancel) }
            ReceiverLivenessEvent.Wake -> if(availability==ReceiverAvailability.WAITING) { effect(ReceiverLivenessEffect.Cancel); lookup() }
            is ReceiverLivenessEvent.Ready -> if(current(event.epoch) && availability==ReceiverAvailability.FINDING) {
                availability=ReceiverAvailability.READY; effect(ReceiverLivenessEffect.Available)
            }
            is ReceiverLivenessEvent.Missing -> if(current(event.epoch) && availability==ReceiverAvailability.FINDING)waitFor(800)
            is ReceiverLivenessEvent.Failed -> if(current(event.epoch) && availability==ReceiverAvailability.FINDING) {
                effect(ReceiverLivenessEffect.Issue(event.message)); waitFor(10000)
            }
            is ReceiverLivenessEvent.Died -> if(current(event.epoch)) {
                epoch++; effect(ReceiverLivenessEffect.Cancel); effect(ReceiverLivenessEffect.Lost); waitFor(800)
            }
            is ReceiverLivenessEvent.Recheck -> if(current(event.epoch) && availability==ReceiverAvailability.WAITING)lookup()
        }
    }
}
