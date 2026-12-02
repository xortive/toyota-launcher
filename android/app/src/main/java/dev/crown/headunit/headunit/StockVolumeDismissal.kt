package dev.crown.headunit.headunit

/**
 * Callback 25 precedes the OEM window, and the OEM hide does nothing until that window is showing.
 * Each lane hides at once, then once per display frame for the first 144 ms and at 250/400 ms,
 * while callback 25 still reports the stock window and Crown owns a permitted replacement.
 */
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
        for(delay in RETRIES)schedule(delay) {
            if(current() && stockVisible())hide { current() && stockVisible() }
        }
    }
    companion object {
        val RETRIES=(16L..144L step 16L).toList()+listOf(250L,400L)
    }
}
