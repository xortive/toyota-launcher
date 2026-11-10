package com.google.android.projection.sink;
/** Compile-only signatures; implementation comes from the installed factory receiver. */
public class InstrumentClusterListener {
    public InstrumentClusterListener() {}
    public void onMediaMetadata(String song, String album, String artist, byte[] artwork, String playlist, int durationSeconds, int ratings) {}
    public void onMediaStatus(int state, String source, int positionSeconds, boolean shuffle, boolean repeat, boolean repeatOne) {}
}
