package com.google.android.projection.protocol;
public abstract class Transport {
    public enum StopReason { HU_BYEBYE }
    public abstract int read(byte[] bytes, int offset, int length);
    public abstract void write(byte[] bytes, int offset, int length);
    public abstract void stopTransport(StopReason reason);
    public void onApplyTcpReadTimout(int value) {}
    public void onApplyTcpReceiveBufferSize(int value) {}
    public void onApplyTcpSendBufferSize(int value) {}
    public int onRetrieveTcpReadTimeout() {return 0;}
    public int onRetrieveTcpReceiveBufferSize() {return 0;}
    public int onRetrieveTcpSendBufferSize() {return 0;}
}
