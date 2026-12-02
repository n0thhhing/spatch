package com.spotify.esperanto.esperantoimpl;

import io.reactivex.rxjava3.core.SingleObserver;
import io.reactivex.rxjava3.disposables.Disposable;

public final class NativeSingleObserver implements SingleObserver<Object> {
    private long nThis;
    private boolean invalidated;

    private NativeSingleObserver() {}
    private synchronized void invalidate() { invalidated = true; }

    @Override public synchronized void onSuccess(Object value) {
        if (!invalidated) handleOnSuccess(value);
    }

    @Override public synchronized void onError(Throwable error) {
        if (!invalidated) handleOnError(error);
    }

    @Override public native void onSubscribe(Disposable subscription);
    private native void handleOnSuccess(Object value);
    private native void handleOnError(Throwable error);
    public native void destroy();
}
