package dev.crown.headunit.media

/** A known module value and a known idle call state are required for a power write. */
fun BluetoothState.powerArguments(enabled:Boolean,calling:Boolean,projection:Boolean,syncing:Boolean):IntArray? {
    if(!connected || powerOn==null || powerOn==enabled || phone.phase !in listOf(0,1,2,6) || phone.active || calling || projection || syncing)return null
    return intArrayOf(if(enabled)1 else 0)
}

/** Sending a power command is not confirmation that the backend applied it. */
class BluetoothPowerTransition {
    private var target:Boolean?=null
    var requested:Boolean?=null; private set
    var unconfirmed=false; private set
    fun request(target:Boolean) { this.target=target; requested=target; unconfirmed=false }
    fun observe(connected:Boolean,value:Boolean?) {
        if(!connected) { requested=null; target=null; unconfirmed=false }
        else if(target!=null && value==target) { requested=null; target=null; unconfirmed=false }
        else if(requested!=null && value==null) { requested=null; unconfirmed=true }
    }
    fun expire() { if(requested!=null) { requested=null; unconfirmed=true } }
    fun cancel() { requested=null; target=null; unconfirmed=false }
}
