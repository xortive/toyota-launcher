package dev.crown.auto;

import com.google.android.projection.protocol.Transport;

/** Preserve transport/configuration behavior and observe successful native queue-flush closure. */
public final class ObservedTransport extends Transport {
    private final Transport delegate;
    private volatile String stoppedBecause;
    public ObservedTransport(Transport delegate) { this.delegate=delegate; }
    @Override public int read(byte[] bytes,int offset,int length) { return delegate.read(bytes,offset,length); }
    @Override public void write(byte[] bytes,int offset,int length) { delegate.write(bytes,offset,length); }
    @Override public void stopTransport(StopReason reason) {
        delegate.stopTransport(reason);
        stoppedBecause=reason.name();
    }
    public String stoppedBecause() { return stoppedBecause; }
    @Override public void onApplyTcpReadTimout(int value) { delegate.onApplyTcpReadTimout(value); }
    @Override public void onApplyTcpReceiveBufferSize(int value) { delegate.onApplyTcpReceiveBufferSize(value); }
    @Override public void onApplyTcpSendBufferSize(int value) { delegate.onApplyTcpSendBufferSize(value); }
    @Override public int onRetrieveTcpReadTimeout() { return delegate.onRetrieveTcpReadTimeout(); }
    @Override public int onRetrieveTcpReceiveBufferSize() { return delegate.onRetrieveTcpReceiveBufferSize(); }
    @Override public int onRetrieveTcpSendBufferSize() { return delegate.onRetrieveTcpSendBufferSize(); }
}
