package dev.crown.headunit.projection

class NativeReceiverSetupException(val step:String,cause:Exception):IllegalStateException("CarPlay $step failed",cause)

/** Stop/uninit settle matches OEM CarLinkService.n; keep the ownership guard before viewport changes. */
class NativeReceiverConfiguration(private val command:(Int,IntArray)->Int,private val pause:(Long)->Unit,
    private val branding:(()->Int)?=null,private val warning:(String)->Unit={}) {
    private fun <T> step(name:String,operation:()->T):T=try { operation() }
        catch(failure:Exception) { throw NativeReceiverSetupException(name,failure) }
    private fun send(code:Int,vararg arguments:Int)=step("command $code") {
        command(code,arguments).also { check(it>=0) { "Native command rejected" } }
    }
    fun configure(viewport:IntArray,driverSide:Int=0) {
        require(driverSide in 0..1)
        send(201,0)
        send(220)
        step("stop/uninitialize settle") { pause(100) }
        step("idle verification (215)") { check(command(215,intArrayOf())==0) { "Native receiver is not idle" } }
        send(218,*viewport)
        // OEM c.m catches branding exceptions and continues essential initialization.
        branding?.let { operation ->
            try { check(operation()>=0) { "Native branding rejected" } }
            catch(failure:Exception) {
                runCatching { warning("CarPlay branding command 213 failed (${failure.javaClass.simpleName})") }
            }
        }
        send(214,driverSide)
        send(219)
        send(223,0)
    }
}
