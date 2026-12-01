package com.spotify.esperanto.esperantoimpl;

// Hand-written so it can expose invalidate(), which Orbit calls by name through JNI when tearing a
// transport down. The RPC entry points stay native; the probe does not drive them yet.
public final class NativeCoroutineTransport {
    private long nThis;
    private volatile boolean invalidated;

    private NativeCoroutineTransport() {}

    public void invalidate() {
        invalidated = true;
    }

    public native void destroy();
    private native byte[] nativeCallSync(String service, String method, byte[] payload);
    private native void startNativeSingle(String service, String method, byte[] payload, SingleCallback callback);
    private native void startNativeStream(String service, String method, byte[] payload, StreamCallback callback);
}
