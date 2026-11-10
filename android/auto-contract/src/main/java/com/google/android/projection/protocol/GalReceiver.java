package com.google.android.projection.protocol;
import android.os.Handler;
/** Compile-time signatures only; the installed receiver supplies implementation and JNI. */
public class GalReceiver {
    public interface AppMessageListener {}
    public interface AudioFocusListener {}
    public interface ProjectedModeIconReceiver {}
    public interface ByeByeHandler {}
    public static class CarInfo {}
    public static class ConnectedDevice {
        public final String deviceName;
        public final int deviceId;
        public ConnectedDevice(String name,int id) { deviceName=name;deviceId=id; }
    }
    public GalReceiver(AppMessageListener app,AudioFocusListener audio,ProjectedModeIconReceiver icons,
        ByeByeHandler bye,Handler handler,CarInfo car,String certificate,String root,String key) {}
    public void carConnectedDevicesRequestCallback() {}
    public void userSwitchRequestCallback(ConnectedDevice device) {}
    public void destroy() {}
}
