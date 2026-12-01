package com.spotify.esperanto.esperantoimpl;

import com.spotify.esperanto.esperanto.CoroutineTransport;

public final class NativeCoroutineTransport implements CoroutineTransport {
    private long nThis;

    private NativeCoroutineTransport() {}

    private void invalidate() {
        // The offline probe has no coroutine subscribers to detach.
    }

    private native byte[] nativeCallSync(String service, String method, byte[] payload);
    private native void startNativeSingle(String service, String method, byte[] payload, SingleCallback callback);
    private native void startNativeStream(String service, String method, byte[] payload, StreamCallback callback);
    private native void destroy();
}
