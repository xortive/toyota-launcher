package dev.crown.headunit.projection

/** Factory f.e sends 0/1 to the mixer observer; 2048/2049 to playback-status LiveData A. */
sealed interface CarplayAudioState {
    data class Mixing(val active:Boolean):CarplayAudioState
    data class Playback(val active:Boolean):CarplayAudioState
    companion object {
        fun decode(raw:Int):CarplayAudioState?=when(raw and 4095) {
            0,1->Mixing(raw==1)
            2048,2049->Playback(raw==2049)
            else->null
        }
    }
}
