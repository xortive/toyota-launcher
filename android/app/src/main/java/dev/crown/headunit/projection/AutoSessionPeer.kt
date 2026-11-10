package dev.crown.headunit.projection

/** Peer identity comes from this GAL's pairing request, never the currently linked HFP phone. */
class AutoSessionPeer {
    private var reported:String?=null
    private var uncertain=false
    private var retired=false
    val address get()=reported.takeUnless {uncertain || retired}
    fun report(raw:String?):Boolean {
        if(retired || uncertain)return false
        val next=AutoDeviceAddress.identity(raw)
        if(next==null) {
            if(reported!=null)uncertain=true
            return false
        }
        if(reported!=null && reported!=next) {uncertain=true;return false}
        reported=next;return true
    }
    fun retire() {retired=true;reported=null}
}
