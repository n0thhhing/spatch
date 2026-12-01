package com.spotify.offline;

import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.disposables.Disposable;

// The core subscribes through observe() and is told whether the app is in the foreground.
public final class NativeForegroundProvider {
    private final Observable<Boolean> foreground;
    private Disposable subscription = Disposable.empty();

    public NativeForegroundProvider(Observable<Boolean> foreground) { this.foreground = foreground; }

    public Observable<Boolean> getForeground() { return foreground; }

    public void observe(NativeForegroundObserver observer) {
        subscription = foreground.subscribe(observer::onForeground);
    }

    public void stop() { subscription.dispose(); }
}
