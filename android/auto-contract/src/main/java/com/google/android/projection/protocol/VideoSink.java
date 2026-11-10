package com.google.android.projection.protocol;
import com.google.android.projection.proto.Protos;
public class VideoSink {
    public static abstract class ProjectionListener {
        public void onCodecConfig(byte[] bytes) {}
        public void onCodecSetup(int codec) {}
        public void onProjectionUpdate(VideoFrame frame) {}
        public void onSourceVideoConfigChanged(int width, int height, Protos.VideoConfiguration configuration) {}
        public void onVideoFocusModeChange(int focus, int reason) {}
        public void onVideoFocusRequest(int focus, int reason) {}
    }
}
