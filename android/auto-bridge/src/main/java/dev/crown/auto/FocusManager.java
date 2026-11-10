package dev.crown.auto;
import com.google.android.projection.sink.GalIntegration;
import com.google.android.projection.sink.audio.AudioFocusManager;
import java.util.function.BooleanSupplier;

/** Radio selection blocks continuous phone media, while stock policy still controls guidance/voice. */
public final class FocusManager extends AudioFocusManager {
    private volatile boolean mediaEnabled = true;
    private volatile boolean carCall = false;
    private final BooleanSupplier calling;
    public FocusManager(GalIntegration gal, BooleanSupplier calling) { super(gal, false); this.calling = calling; }
    public void setMediaEnabled(boolean enabled) { mediaEnabled = enabled; }
    public boolean setCarCall(boolean active) {
        if (carCall == active) return false;
        carCall = active;
        if (active) super.notifyCarHighPrioritySoundStart(); else super.notifyCarHighPrioritySoundEnd();
        return true;
    }
    @Override public void handleAudioFocusRequest(int request) {
        if (!carCall && calling.getAsBoolean()) setCarCall(true);
        super.handleAudioFocusRequest(request);
    }
    @Override public boolean canPhonePlay(int streamType) {
        return !carCall && !calling.getAsBoolean() && (streamType != 3 || mediaEnabled) && super.canPhonePlay(streamType);
    }
}
