package dev.crown.headunit.projection

sealed interface ProjectionFirmwareWrite {
    data class Property(val name:String,val value:String):ProjectionFirmwareWrite
    data class Command(val command:Int,val values:List<Int>):ProjectionFirmwareWrite
}

/** Factory status publication only. It must never select FYT audio source 10 or play music. */
class ProjectionFirmwareStatus(private val write:(ProjectionFirmwareWrite)->Unit) {
    private var protocol=ProjectionTransport.NONE
    private var phase:ProjectionPhase?=null
    private var attempt:Long?=null
    private var nativeState:Int?=null
    private var nowPlayingReady=false
    private val properties=mutableMapOf<String,String>()
    private val commands=mutableMapOf<Int,List<Int>>()

    fun transition(state:ProjectionState) {
        if(protocol==state.transport && phase==state.phase && attempt==state.attempt)return
        if(attempt!=state.attempt || protocol!=state.transport) {nativeState=null;nowPlayingReady=false}
        attempt=state.attempt
        protocol=state.transport; phase=state.phase
        when(state.phase) {
            ProjectionPhase.IDLE,ProjectionPhase.RETRYING -> reset()
            ProjectionPhase.FAILED -> if(state.failure?.phase!=ProjectionPhase.STOPPING)reset()
            ProjectionPhase.STOPPING -> Unit // Retain status until the session really releases ownership.
            else -> {
                val active=state.phase in setOf(ProjectionPhase.NEGOTIATING,ProjectionPhase.CONNECTED) || nativeState?.let { it>0 }==true
                property(TYPE,if(!active)"0" else if(protocol.auto)"2" else "1")
                val mode=mode(protocol)
                val link=when(state.phase) {
                    ProjectionPhase.CONNECTED -> 5
                    ProjectionPhase.NEGOTIATING -> if(protocol.auto)4 else nativeState?.let(::nativeLink) ?: 254
                    else -> null
                }
                if(link!=null)command(182,mode,link)
                if(protocol.auto)property(CARPLAY_MEDIA,"false")
            }
        }
    }

    /** Native 100 states map to the factory LinkState values, not Crown's phase ordinal. */
    fun nativeConnection(state:Int) {
        if(protocol.auto)return
        val link=nativeLink(state) ?: return
        nativeState=state
        property(TYPE,if(state==0)"0" else "1")
        command(182,if(state==0)-1 else mode(protocol),link)
        if(state==0) { nowPlayingReady=false;call(0); property(CARPLAY_MEDIA,"false") }
    }

    /** Factory c.x preserves 1 and 2 for command 170; all other raw states publish 0.
     * Raw values greater than zero still mean an active call for audio policy, separately. */
    fun call(rawState:Int) { command(170,if(rawState in 1..2)rawState else 0) }

    /** The factory's shared media flag follows playback-audio and metadata playback events; it is not a mixing request. */
    fun audio(state:Int) {
        if(protocol.auto || nowPlayingReady)return
        (CarplayAudioState.decode(state) as? CarplayAudioState.Playback)?.let {property(CARPLAY_MEDIA,it.active.toString())}
    }
    /** Factory 113 kind2 sets LiveData B; metadata then owns the shared playback status. */
    fun nowPlayingReady() {if(!protocol.auto)nowPlayingReady=true}
    fun playback(status:Int) {
        if(protocol.auto)return
        when(status) { 1->property(CARPLAY_MEDIA,"true"); 2->property(CARPLAY_MEDIA,"false") }
    }
    fun reset() {
        nativeState=null;nowPlayingReady=false
        property(TYPE,"0"); property(CARPLAY_MEDIA,"false"); call(0); command(182,-1,3)
    }
    /** Rebind republishes current status only; it never replays a source or playback action. */
    fun republish() {
        properties.forEach { (name,value)->write(ProjectionFirmwareWrite.Property(name,value)) }
        commands.forEach { (command,values)->write(ProjectionFirmwareWrite.Command(command,values)) }
    }
    private fun nativeLink(state:Int):Int?=when(state) { 0->3; 1->4; 2->6; 3->7; 4->5; else->null }
    private fun property(name:String,value:String) {
        if(properties[name]==value)return
        properties[name]=value; write(ProjectionFirmwareWrite.Property(name,value))
    }
    private fun command(command:Int,vararg values:Int) {
        val value=values.toList()
        if(commands[command]==value)return
        commands[command]=value; write(ProjectionFirmwareWrite.Command(command,value))
    }
    companion object {
        const val TYPE="sys.carlink.type"
        const val CARPLAY_MEDIA="sys.carlink.7731_cp_media"
        fun mode(transport:ProjectionTransport)=when(transport) {
            ProjectionTransport.CARPLAY_USB->0; ProjectionTransport.CARPLAY_WIFI->1
            ProjectionTransport.AUTO_USB->2; ProjectionTransport.AUTO_WIFI->3
            ProjectionTransport.NONE->-1
        }
    }
}
