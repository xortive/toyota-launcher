package dev.crown.headunit.projection

/** Retain native stream activity while call/focus policy temporarily suppresses audible routes. */
data class AutoAudioStreams(val media:Boolean=false,val navigation:Boolean=false,val system:Boolean=false,val assistant:Boolean=false) {
    fun update(kind:String,active:Boolean)=when(kind) {
        "media"->copy(media=active);"navigation"->copy(navigation=active);"voice2"->copy(system=active);"assistant"->copy(assistant=active);else->this
    }
    fun routed(mediaAllowed:Boolean,guidanceAllowed:Boolean,systemAllowed:Boolean,calling:Boolean)=AutoAudioStreams(
        media && mediaAllowed && !calling,navigation && guidanceAllowed && !calling,
        system && systemAllowed && !calling,assistant && systemAllowed && !calling)
}
