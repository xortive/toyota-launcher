package com.google.android.projection.sink.audio;
import com.google.android.projection.sink.GalIntegration;
/** Compile-only signatures; implementation comes from the installed factory receiver. */
public class AudioFocusManager {
    public AudioFocusManager(GalIntegration gal, boolean restricted) {}
    public boolean canPhonePlay(int streamType) { return false; }
    public void notifyCarHighPrioritySoundStart() {}
    public void notifyCarHighPrioritySoundEnd() {}
    public void handleAudioFocusRequest(int request) {}
}
