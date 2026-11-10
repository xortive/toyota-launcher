package dev.crown.auto;
import com.google.android.projection.proto.Protos;
import com.google.android.projection.protocol.VideoFrame;
import com.google.android.projection.protocol.VideoSink;
import java.util.function.BiConsumer;

/** Loaded in the receiver's class loader; no factory classes are packaged in our APK. */
public final class VideoListener extends VideoSink.ProjectionListener {
    private final BiConsumer<String, Object[]> callback;
    public VideoListener(BiConsumer<String, Object[]> callback) { this.callback = callback; }
    @Override public void onCodecConfig(byte[] bytes) { callback.accept("config", new Object[]{bytes}); }
    @Override public void onProjectionUpdate(VideoFrame frame) { callback.accept("frame", new Object[]{frame}); }
    @Override public void onSourceVideoConfigChanged(int width, int height, Protos.VideoConfiguration configuration) {
        callback.accept("size", new Object[]{width, height, configuration});
    }
    @Override public void onVideoFocusModeChange(int focus, int reason) { callback.accept("focus", new Object[]{focus, reason}); }
    @Override public void onVideoFocusRequest(int focus, int reason) { callback.accept("focusRequest", new Object[]{focus, reason}); }
}
