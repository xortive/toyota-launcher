package dev.crown.headunit.headunit

/** Callback 25 precedes the OEM window. Retry UI-only dismissal briefly, while Crown owns a replacement. */
class StockVolumeDismissal(private val schedule:(Long,()->Unit)->Unit,private val cancelScheduled:()->Unit,
    private val owned:()->Boolean,private val stockVisible:()->Boolean,private val hide:((()->Boolean)->Unit)) {
    @Volatile private var generation=0L
    fun cancel() { generation++;cancelScheduled() }
    fun show() {
        cancel()
        val lease=generation
        fun current()=lease==generation && owned()
        if(!current())return
        // This guard is checked again by the serialized Toolkit worker, immediately before sending.
        hide(::current)
        for(delay in listOf(50L,150L,350L))schedule(delay) {
            if(current() && stockVisible())hide { current() && stockVisible() }
        }
    }
}
