package com.spotify.esperanto.esperantoimpl;

import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.core.ObservableEmitter;
import io.reactivex.rxjava3.core.SingleEmitter;

public final class NativeTransport implements Transport {
    private long nThis;

    private NativeTransport() {}

    private void invalidate() {
        // The probe has no transport subscribers to detach.
    }

    public native byte[] callSync(String service, String method, byte[] payload);
    public native void destroy();
    private native void handleSingleSubscription(SingleEmitter emitter, String service, String method, byte[] payload);
    private native void handleStreamSubscription(ObservableEmitter emitter, String service, String method, byte[] payload);
}
