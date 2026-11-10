package dev.crown.headunit.media

enum class RadioFailure { WRAPPER, OPEN, AREA, TUNE }

/** One selected-source lease owns bounded recovery; retiring it invalidates queued work. */
class RadioRecovery {
    var generation=0; private set
    var failures=0; private set
    var failure:RadioFailure?=null; private set
    var ready=false; private set
    private var selected=false
    fun begin():Int { generation++; selected=true; failures=0; failure=null; ready=false; return generation }
    fun retire() { generation++; selected=false; ready=false }
    fun current(lease:Int)=selected && generation==lease
    fun healthy(lease:Int):Boolean {
        if(!current(lease))return false
        ready=true;failure=null;return true
    }
    /** At most three recovery opens per explicit source selection. Success does not reset that budget. */
    fun failed(lease:Int,value:RadioFailure):Long? {
        if(!current(lease))return null
        ready=false;failure=value;failures++
        return if(failures<=3)2000L else null
    }
}
