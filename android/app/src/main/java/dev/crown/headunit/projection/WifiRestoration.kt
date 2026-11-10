package dev.crown.headunit.projection

/** Recovery marker can be persisted across service/process recreation. A retry retains takeover. */
class WifiRestoration(rememberedEnabled:Boolean=false) {
    var required=rememberedEnabled; private set
    var requested=false; private set
    val shouldEnable get()=requested && required
    fun takeover(enabled:Boolean) { required=required || enabled; requested=false }
    fun end(keepDisabled:Boolean) { requested=!keepDisabled }
    fun observedEnabled() { if(requested)required=false }
}
