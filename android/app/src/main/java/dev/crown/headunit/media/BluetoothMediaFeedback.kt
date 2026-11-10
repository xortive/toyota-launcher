package dev.crown.headunit.media

object BluetoothMediaFeedback {
    fun duration(value:Int?)=value?.takeIf { it>0 }
    fun position(value:Int?)=value?.takeIf { it>=0 }
    fun artwork(value:String?)=value?.takeIf { it.length in 1..4096 && it.startsWith('/') && '\u0000' !in it }
    fun codec(value:Int?):String?=when(value) {
        1->"SBC";2->"MP3";3->"AAC";4->"FastStream";5->"aptX";6->"aptX Sprint";7->"aptX HD";8->"aptX LL";else->null
    }
}
