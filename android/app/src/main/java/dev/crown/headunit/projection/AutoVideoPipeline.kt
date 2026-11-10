package dev.crown.headunit.projection

interface AutoVideoCodec:AutoCloseable {
    fun submit(bytes:ByteArray,timestamp:Long)
    fun drain()
}

/** Serialized decoder ownership. Surface epochs reject callbacks from released codecs. */
class AutoVideoPipeline(private val create:(Any,Int,Int,()->Unit)->AutoVideoCodec,
    private val failed:(String)->Unit,private val firstRendered:()->Unit) {
    private var output:Any?=null
    private var codec:AutoVideoCodec?=null
    private var configuration:ByteArray?=null
    private var received=false
    private var width=1280; private var height=720
    private var stopped=false
    private var broken=false
    var epoch=0L; private set
    var rendered=false; private set
    val decoding get()=codec!=null && !stopped && !broken
    val awaitingRender get()=decoding && (configuration!=null || received) && !rendered
    fun surface(value:Any?) {
        if(stopped || broken || value===output)return
        retire(); output=value; open()
    }
    fun size(w:Int,h:Int) {
        if(stopped || broken)return
        if(w!=1280 || h!=720) { fail("unsupported viewport"); return }
        if(width==w && height==h)return
        retire(); width=w; height=h; open()
    }
    fun configuration(bytes:ByteArray) {
        if(stopped || broken)return
        configuration=bytes.copyOf()
        operation("configuration") { codec?.submit(bytes,0) }
    }
    fun frame(bytes:ByteArray,timestamp:Long) { operation("input") { received=true; codec?.submit(bytes,timestamp) } }
    fun drain() { operation("output") { codec?.drain() } }
    fun renderTimeout(expected:Long) {
        if(expected==epoch && awaitingRender)fail("first rendered frame timed out")
    }
    private fun open() {
        val surface=output ?: return
        val expected=epoch
        operation("configure") {
            codec=create(surface,width,height) {
                if(expected==epoch && decoding && !rendered) { rendered=true; firstRendered() }
            }
            configuration?.let { codec?.submit(it,0) }
        }
    }
    private fun operation(stage:String,action:()->Unit) {
        if(stopped || broken)return
        try { action() } catch(failure:Exception) { fail("$stage (${receiverRootCause(failure).javaClass.simpleName})") }
    }
    private fun fail(reason:String) {
        if(stopped || broken)return
        broken=true; retire(); failed("Android Auto video $reason")
    }
    private fun retire() {
        epoch++; rendered=false
        val old=codec; codec=null
        runCatching { old?.close() }
    }
    fun close() { if(!stopped) { stopped=true; retire(); output=null; configuration=null } }
}

/** A configured viewport is negotiation evidence; it is not proof of streaming or rendering. */
class AutoVideoReadiness(private val connected:()->Unit,private val progress:(String)->Unit) {
    private var negotiated=false
    private var streaming=false
    private var visible=false
    private var rendered=false
    private var ready=false
    fun negotiated() { if(!negotiated) { negotiated=true; progress("auto-video-negotiated") }; publish() }
    fun frame() { if(!streaming) { streaming=true; progress("auto-video-streaming") }; publish() }
    fun surface(present:Boolean) { if(visible!=present)rendered=false; visible=present; publish() }
    fun rendered() { if(!visible)return; rendered=true; progress("auto-video-rendered"); publish() }
    private fun publish() {
        if(!ready && negotiated && streaming && (!visible || rendered)) { ready=true; connected() }
    }
}
