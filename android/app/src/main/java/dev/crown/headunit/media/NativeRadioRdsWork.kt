package dev.crown.headunit.media

/** One queued refresh, retaining the latest AF frequency until its worker consumes the batch. */
class NativeRadioRdsWork<T> {
    data class Update<T>(val target:T,val generation:Int,val frequency:Int?)
    private var pending:Update<T>?=null
    private var queued=false
    @Synchronized fun offer(target:T,generation:Int,event:NativeRadioRdsEvent):Boolean {
        val previous=pending?.takeIf { it.target===target && it.generation==generation }
        pending=Update(target,generation,if(event.id==9)event.data else previous?.frequency)
        if(queued)return false
        queued=true;return true
    }
    @Synchronized fun take():Update<T>? { val next=pending;pending=null;queued=false;return next }
}
