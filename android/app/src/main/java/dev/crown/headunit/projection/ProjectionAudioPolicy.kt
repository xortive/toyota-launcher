package dev.crown.headunit.projection

/** A temporary projected prompt never owns the user's continuous music source. */
data class ProjectionAudioSnapshot(
    val mediaPlaying:Boolean=false,
    val projectionSelected:Boolean=false,
    val mediaFocus:Boolean=false,
    val navigationFocus:Boolean=false,
    val voiceFocus:Boolean=false,
    val callActive:Boolean=false,
    val navigationRoute:Boolean=false,
    val voiceRoute:Boolean=false,
    val callRoute:Boolean=false
)

data class ProjectionAudioRoute(val command:Int,val active:Boolean)
data class ProjectionAudioUpdate(
    val snapshot:ProjectionAudioSnapshot,
    val routes:List<ProjectionAudioRoute>,
    val releaseDeadline:Long?
)

/**
 * OEM mixer routes: 156 voice, 159 call, 157 projected media/navigation.
 * The factory delays route 157 release by three seconds. Explicit guidance is also mixed over FM,
 * without the factory's navigation-triggered source takeover. Clock and timer effects stay outside.
 */
class ProjectionAudioPolicy(private val now:()->Long) {
    private val navigation=mutableSetOf<String>()
    private val voices=mutableSetOf<String>()
    private val calls=mutableSetOf<String>()
    private var playing=false
    private var selected=false
    private var navigationRoute=false
    private var voiceRoute=false
    private var callRoute=false
    private var releaseDeadline:Long?=null
    val snapshot:ProjectionAudioSnapshot get()=ProjectionAudioSnapshot(
        playing,selected,playing && selected,navigation.isNotEmpty(),
        voices.isNotEmpty(),calls.isNotEmpty(),navigationRoute,voiceRoute,callRoute
    )
    fun media(active:Boolean,restartGrace:Boolean=false):ProjectionAudioUpdate {
        playing=active;return reconcile(restartGrace=restartGrace)
    }
    fun source(projectionSelected:Boolean)=change { selected=projectionSelected }
    fun navigation(active:Boolean,channel:String="native")=change { update(navigation,channel,active) }
    fun voice(active:Boolean,channel:String="native")=change { update(voices,channel,active) }
    fun call(active:Boolean,channel:String="native")=change { update(calls,channel,active) }
    fun expire():ProjectionAudioUpdate=reconcile()
    fun reset():ProjectionAudioUpdate {
        playing=false; navigation.clear(); voices.clear(); calls.clear(); releaseDeadline=null
        return reconcile(immediate=true)
    }
    private fun update(channels:MutableSet<String>,channel:String,active:Boolean) {
        if(active) channels.add(channel) else channels.remove(channel)
    }
    private inline fun change(action:()->Unit):ProjectionAudioUpdate { action(); return reconcile() }
    private fun reconcile(immediate:Boolean=false,restartGrace:Boolean=false):ProjectionAudioUpdate {
        val effects=mutableListOf<ProjectionAudioRoute>()
        val voice=voices.isNotEmpty(); val call=calls.isNotEmpty()
        if(voice!=voiceRoute) { voiceRoute=voice; effects.add(ProjectionAudioRoute(156,voice)) }
        if(call!=callRoute) { callRoute=call; effects.add(ProjectionAudioRoute(159,call)) }
        val guidance=navigation.isNotEmpty() || playing && selected
        if(guidance) {
            releaseDeadline=null
            if(!navigationRoute) { navigationRoute=true; effects.add(ProjectionAudioRoute(157,true)) }
        } else if(navigationRoute) {
            if(immediate) releaseDeadline=null
            else if(releaseDeadline==null || restartGrace) releaseDeadline=now()+RELEASE_DELAY_MS
            if(immediate || now()>=(releaseDeadline ?: Long.MAX_VALUE)) {
                navigationRoute=false; releaseDeadline=null; effects.add(ProjectionAudioRoute(157,false))
            }
        }
        return ProjectionAudioUpdate(snapshot,effects.toList(),releaseDeadline)
    }
    companion object { const val RELEASE_DELAY_MS=3000L }
}

/** Persistent CarPlay music ownership is independent of native audio-on/off packets.
 * Android Auto's GAL owns its own full media focus. Temporary prompts still mix over radio.
 */
data class ProjectionFocusPlan(val music:Boolean,val auxiliary:Boolean,val guidance:Boolean,val speech:Boolean) {
    companion object {
        fun from(audio:ProjectionAudioSnapshot,connected:Boolean,androidAuto:Boolean,holdingMusic:Boolean):ProjectionFocusPlan {
            val speech=audio.voiceFocus || audio.callActive
            return ProjectionFocusPlan(
                connected && !androidAuto && audio.projectionSelected && (!speech || holdingMusic),
                connected && audio.mediaFocus && !speech,
                connected && audio.navigationFocus && !speech,
                connected && speech
            )
        }
    }
}
