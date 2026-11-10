package dev.crown.auto;
import android.net.ConnectivityManager;
import java.util.function.IntConsumer;
/** Loaded against the headunit framework, independently of the OEM GAL classes. */
public final class TetherCallback extends ConnectivityManager.OnStartTetheringCallback {
    private final IntConsumer callback;
    public TetherCallback(IntConsumer callback) { this.callback = callback; }
    @Override public void onTetheringStarted() { callback.accept(0); }
    @Override public void onTetheringFailed() { callback.accept(1); }
}
