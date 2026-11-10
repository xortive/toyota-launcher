package dev.crown.headunit.projection

/** The OEM termination callback can be forced by its watchdog while threads still run. */
data class AutoIoSnapshot(val known:Boolean=false,val reader:Thread.State?=null,
    val writer:Thread.State?=null,val remaining:Long?=null,val notified:Boolean=false) {
    fun retired(started:Boolean):Boolean = known && if(!started)
        reader==null && writer==null
    else reader==Thread.State.TERMINATED && writer==Thread.State.TERMINATED && remaining==0L && notified
}

/** Runs off the session owner. Observation expiry never authorizes native destruction. */
class AutoIoRetirement(private val inspect:()->AutoIoSnapshot,
    private val now:()->Long,private val pause:(Long)->Unit) {
    fun await(started:Boolean,timeoutMs:Long=3500):Boolean {
        val deadline=now()+timeoutMs
        while(true) {
            val snapshot=runCatching(inspect).getOrDefault(AutoIoSnapshot())
            if(snapshot.retired(started))return true
            val remaining=deadline-now()
            if(remaining<=0)return false
            try {pause(minOf(50,remaining))}
            catch(_:InterruptedException) {Thread.currentThread().interrupt();return false}
        }
    }
}

/** Process ownership survives service recreation and failed native retirement. */
class AutoReceiverLease {
    private var owner:Any?=null
    @Synchronized fun acquire():Any? = if(owner!=null)null else Any().also {owner=it}
    @Synchronized fun release(lease:Any,clean:Boolean) {
        if(clean && owner===lease)owner=null
    }
}
