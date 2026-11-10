package dev.crown.headunit.projection

/** EOF may be a native socket replacement. Report loss only if no replacement arrives in 2s. */
class CarplayVideoRecovery(private val schedule:(Long,Long)->Unit,private val cancel:()->Unit,
    private val failed:(Long,String)->Unit) {
    private var epoch=0L
    private var pending:Pair<Long,String>?=null
    private var closed=false
    @Synchronized fun connected():Long {
        epoch++; pending=null; cancel(); return epoch
    }
    @Synchronized fun lost(connection:Long,attempt:Long?,message:String) {
        if(closed || connection!=epoch || attempt==null)return
        pending=attempt to message; schedule(epoch,2000)
    }
    @Synchronized fun timeout(connection:Long) {
        if(closed || connection!=epoch)return
        val loss=pending ?: return
        pending=null; failed(loss.first,loss.second)
    }
    @Synchronized fun close() { closed=true; epoch++; pending=null; cancel() }
}
