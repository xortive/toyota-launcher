package dev.crown.headunit.media

import android.content.Context
import dev.crown.headunit.toolkit.FytToolkit
import dev.crown.headunit.toolkit.mainThreadExecutor
import java.util.concurrent.Executor

/**
 * One user of one Toolkit module over the shared [FytToolkit] connection. [update] receives feedback for [codes]
 * and [connection] the module's ready state, both on [callbacks] (the main thread by default). Commands are never
 * replayed. Every method may be called from any thread.
 */
class FytModule(context:Context,private val id:Int,private val codes:List<Int>,
    private val update:(Int,IntArray?,Array<String>?)->Unit,private val connection:(Boolean)->Unit,
    private val toolkit:FytToolkit=FytToolkit.get(context),private val callbacks:Executor=mainThreadExecutor) {
    @Volatile private var client:FytToolkit.Client?=null
    @Synchronized fun start() { if(client==null) client=toolkit.open(id,codes,callbacks,update,connection) }
    /** Skipped when the module is not ready, or when [allowed] (checked on the module lane just before writing) is false.
     *  [release] is written 100 ms after [values], as a key release. [failed] runs on the callback thread. */
    fun send(command:Int,values:IntArray?=null,strings:Array<String>?=null,allowed:()->Boolean={true},
             release:IntArray?=null,failed:(Exception)->Unit={}) {
        val current=client ?: return
        toolkit.send(current,command,values,strings,release,allowed,failed)
    }
    /** Re-reads registered feedback after an observed hardware or profile change; never replays commands. */
    fun refresh(keys:List<Int>) { client?.let { toolkit.refresh(it,keys) } }
    /** Runs [block] on the callback thread once the reads and commands queued so far have finished and been delivered. */
    fun afterQueued(block:()->Unit) { client?.let { toolkit.afterQueued(it,block) } }
    @Synchronized fun close() { client?.let(toolkit::close); client=null }
}
