package com.spotify.esperanto.esperantoimpl;

import io.reactivex.rxjava3.core.Observer;
import io.reactivex.rxjava3.disposables.Disposable;

public final class NativeObserver implements Observer<Object> {
    private long nThis;
    private boolean invalidated;

    private NativeObserver() {}
    private synchronized void invalidate() { invalidated = true; }

    @Override public synchronized void onNext(Object value) {
        if (!invalidated) handleOnNext(value);
    }

    @Override public void onError(Throwable error) {
        android.util.Log.e("SpatchOrbit", "Offline transport stream failed", error);
    }

    @Override public void onComplete() {
        // The native stream bridge consumes values only.
    }

    @Override public native void onSubscribe(Disposable subscription);
    private native void handleOnNext(Object value);
    public native void destroy();
}
