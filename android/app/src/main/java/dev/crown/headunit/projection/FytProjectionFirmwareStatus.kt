package dev.crown.headunit.projection

import android.content.Context
import dev.crown.headunit.media.FytModule

/** Writes only recovered OEM status outputs; mixer exclusions do not suppress status publication. */
class FytProjectionFirmwareStatus(context:Context,private val event:(String)->Unit) {
    private val system:FytModule=FytModule(context,0,emptyList(),{ _,_,_-> },{ connected ->
        if(connected)synchronized(this) { policy.republish() }
    })
    private val policy:ProjectionFirmwareStatus=ProjectionFirmwareStatus { value -> when(value) {
        is ProjectionFirmwareWrite.Command -> system.send(value.command,value.values.toIntArray())
        is ProjectionFirmwareWrite.Property -> runCatching {
            Class.forName("android.os.SystemProperties").getMethod("set",String::class.java,String::class.java)
                .invoke(null,value.name,value.value)
        }.onFailure { event("Projection firmware status unavailable property=${value.name}") }.let { Unit }
    } }
    fun start()=system.start()
    fun close()=system.close()
    @Synchronized fun transition(state:ProjectionState)=policy.transition(state)
    @Synchronized fun nativeConnection(state:Int)=policy.nativeConnection(state)
    @Synchronized fun call(rawState:Int)=policy.call(rawState)
    @Synchronized fun audio(state:Int)=policy.audio(state)
    @Synchronized fun playback(status:Int)=policy.playback(status)
    @Synchronized fun nowPlayingReady()=policy.nowPlayingReady()
    @Synchronized fun reset()=policy.reset()
}
