package dev.crown.auto;
import com.google.android.projection.sink.InstrumentClusterListener;
import java.util.function.BiConsumer;

/** Receives real GAL metadata without the factory listener's metadata logging/UI handler. */
public final class MediaListener extends InstrumentClusterListener {
    private final BiConsumer<String, Object[]> callback;
    public MediaListener(BiConsumer<String, Object[]> callback) { this.callback = callback; }
    @Override public void onMediaMetadata(String song, String album, String artist, byte[] artwork, String playlist, int duration, int ratings) {
        byte[] copy = artwork != null && artwork.length <= 4194304 ? artwork.clone() : null;
        callback.accept("metadata", new Object[]{song, album, artist, copy, duration});
    }
    @Override public void onMediaStatus(int state, String source, int position, boolean shuffle, boolean repeat, boolean repeatOne) {
        callback.accept("status", new Object[]{state, position, shuffle, repeat, repeatOne});
    }
}
