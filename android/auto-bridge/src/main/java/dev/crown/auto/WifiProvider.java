package dev.crown.auto;
import com.google.android.projection.protocol.CarWifi;
import java.util.function.Supplier;
public final class WifiProvider extends CarWifi {
    private final Supplier<Object> credentials;
    public WifiProvider(Supplier<Object> credentials) { this.credentials=credentials; }
    @Override public CarWifiCredentials getCarWifiCredentials() { return (CarWifiCredentials) credentials.get(); }
}
