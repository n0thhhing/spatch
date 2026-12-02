package com.spotify.esperanto.esperantoimpl;

import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.core.ObservableEmitter;
import io.reactivex.rxjava3.core.SingleEmitter;

public final class NativeTransport implements Transport {
    private long nThis;
    private volatile boolean invalidated;

    private NativeTransport() {}

    private void invalidate() {
        invalidated = true;
    }

    public void subscribe(ObservableEmitter emitter, String service, String method, byte[] payload) {
        if (invalidated) {
            throw new IllegalStateException("Orbit transport is closed");
        }
        handleStreamSubscription(emitter, service, method, payload);
    }

    // Spotify's NativeTransport bridges Rx subscriptions into the core through these two natives.
    @Override public io.reactivex.rxjava3.core.Single<byte[]> callSingle(String service, String method, byte[] payload) {
        return io.reactivex.rxjava3.core.Single.create(emitter -> handleSingleSubscription(emitter, service, method, payload));
    }

    @Override public io.reactivex.rxjava3.core.Observable<byte[]> callStream(String service, String method, byte[] payload) {
        return io.reactivex.rxjava3.core.Observable.create(emitter -> subscribe(emitter, service, method, payload));
    }

    public native byte[] callSync(String service, String method, byte[] payload);
    public native void destroy();
    private native void handleSingleSubscription(SingleEmitter emitter, String service, String method, byte[] payload);
    private native void handleStreamSubscription(ObservableEmitter emitter, String service, String method, byte[] payload);
}
