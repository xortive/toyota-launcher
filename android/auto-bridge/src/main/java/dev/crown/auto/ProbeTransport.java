package dev.crown.auto;
import com.google.android.projection.protocol.Transport;
import java.util.Arrays;
import java.util.function.Consumer;

/** No phone simulation: a blocking transport used only by the shell-only JNI startup probe. */
public final class ProbeTransport extends Transport {
    private final Consumer<byte[]> outgoing;
    private boolean stopped;
    private String stopReason;
    public synchronized String stoppedBecause() { return stopReason; }
    public ProbeTransport(Consumer<byte[]> outgoing) { this.outgoing = outgoing; }
    @Override public synchronized int read(byte[] bytes, int offset, int length) {
        while (!stopped) {
            try { wait(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return -1; }
        }
        return -1;
    }
    @Override public void write(byte[] bytes, int offset, int length) { outgoing.accept(Arrays.copyOfRange(bytes, offset, offset + length)); }
    @Override public synchronized void stopTransport(StopReason reason) { stopReason = reason.name(); stopped = true; notifyAll(); }
}
