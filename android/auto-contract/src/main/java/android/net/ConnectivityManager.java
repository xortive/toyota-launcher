package android.net;
/** Compile-only Android 10 hidden API shape. Never included in the APK. */
public class ConnectivityManager {
    public static abstract class OnStartTetheringCallback {
        public void onTetheringStarted() {}
        public void onTetheringFailed() {}
    }
}
