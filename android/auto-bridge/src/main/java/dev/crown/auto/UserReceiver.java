package dev.crown.auto;
import android.os.Handler;
import com.google.android.projection.protocol.GalReceiver;
import java.util.function.BiConsumer;

/** Retains the installed JNI receiver and restores its discarded device callbacks. */
public final class UserReceiver extends GalReceiver {
    private volatile BiConsumer<String,Object> listener;
    private volatile boolean retired;
    public UserReceiver(AppMessageListener app,AudioFocusListener audio,ProjectedModeIconReceiver icons,
        ByeByeHandler bye,Handler handler,CarInfo car,String certificate,String root,String key,
        BiConsumer<String,Object> listener) {
        super(app,audio,icons,bye,handler,car,certificate,root,key);
        this.listener=listener;
    }
    // Native initialization precedes subclass fields. There is no started transport yet;
    // an early callback must not dereference an unbound listener.
    @Override public void carConnectedDevicesRequestCallback() {
        BiConsumer<String,Object> target=listener;
        if(!retired && target!=null) target.accept("devices",null);
    }
    @Override public void userSwitchRequestCallback(ConnectedDevice device) {
        BiConsumer<String,Object> target=listener;
        if(!retired && target!=null) target.accept("switch",device);
    }
    public void retireUserCallbacks() { retired=true;listener=null; }
    @Override public void destroy() { retireUserCallbacks();super.destroy(); }
}
