package com.spotify.esperanto.esperantoimpl;

import io.reactivex.rxjava3.core.Observer;
import io.reactivex.rxjava3.disposables.Disposable;

// Hand-written so invalidate()/onNext() have real bodies (Orbit calls them by name through JNI when wiring a
// stream subscription). It is a real RxJava Observer so a host-returned Observable can push into it;
// handleOnNext / onSubscribe / destroy stay native.
public final class NativeObserver implements Observer<Object> {
    private long nThis;
    private volatile boolean isInvalidated;

    private NativeObserver() {}

    public void invalidate() {
        isInvalidated = true;
    }

    public void onComplete() {}

    public void onError(Throwable error) {
        throw new RuntimeException("onError into NativeObserver is not supported", error);
    }

    public void onNext(Object data) {
        if (!isInvalidated) handleOnNext(data);
    }

    public native void destroy();
    public native void handleOnNext(Object data);
    public native void onSubscribe(Disposable disposable);
}
