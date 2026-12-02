package com.spotify.esperanto.esperantoimpl;

import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.ObservableEmitter;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.core.SingleEmitter;

public final class NativeTransport implements Transport {
    private long nThis;
    private volatile boolean invalidated;

    private NativeTransport() {}

    private void invalidate() {
        invalidated = true;
    }

    public boolean isOpen() {
        return !invalidated && nThis != 0;
    }

    public void subscribe(ObservableEmitter emitter, String service, String method, byte[] payload) {
        requireOpen();
        handleStreamSubscription(emitter, service, method, payload);
    }

    public void request(SingleEmitter emitter, String service, String method, byte[] payload) {
        requireOpen();
        handleSingleSubscription(emitter, service, method, payload);
    }

    @Override public Single<byte[]> callSingle(String service, String method, byte[] payload) {
        return Single.create(emitter -> request(emitter, service, method, payload));
    }

    @Override public Observable<byte[]> callStream(String service, String method, byte[] payload) {
        return Observable.create(emitter -> subscribe(emitter, service, method, payload));
    }

    private void requireOpen() {
        if (!isOpen()) {
            throw new IllegalStateException("Orbit transport is closed");
        }
    }

    public native byte[] callSync(String service, String method, byte[] payload);
    public native void destroy();
    private native void handleSingleSubscription(SingleEmitter emitter, String service, String method, byte[] payload);
    private native void handleStreamSubscription(ObservableEmitter emitter, String service, String method, byte[] payload);
}
