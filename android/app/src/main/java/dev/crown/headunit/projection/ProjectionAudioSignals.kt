package dev.crown.headunit.projection

/** Several projected channels can overlap; ending one must not cancel another's FYT voice route. */
class ProjectionAudioSignals {
    private val active=mutableSetOf<String>()
    fun update(channel:String,playing:Boolean):Boolean {
        if(channel=="reset")active.clear()
        else if(playing)active.add(channel) else active.remove(channel)
        return active.isNotEmpty()
    }
}
