package dev.crown.headunit.projection

/**
 * Projection worker. Orders one session teardown: Android Auto and the native receiver stop first, in any order;
 * the hotspot stops only after both, so the phone is not dropped from Wi-Fi while a receiver still serves it.
 * [completed] runs once, with whether every part stopped cleanly.
 */
class TeardownJoin(private val stopHotspot:(done:(Boolean)->Unit)->Unit,private val completed:(clean:Boolean)->Unit) {
    private var autoDone=false
    private var nativeDone=false
    private var hotspotDone=false
    private var hotspotStopping=false
    private var finished=false
    private var clean=true
    fun autoStopped(ok:Boolean) { clean=clean && ok; autoDone=true; advance() }
    fun nativeStopped(ok:Boolean) { clean=clean && ok; nativeDone=true; advance() }
    private fun advance() {
        if(autoDone && nativeDone && !hotspotStopping) {
            hotspotStopping=true
            stopHotspot { ok -> clean=clean && ok; hotspotDone=true; advance() }
        }
        if(hotspotDone && !finished) { finished=true; completed(clean) }
    }
}
