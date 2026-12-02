package com.spotify.offline;

public final class NativeForegroundProvider {
    public void observe(NativeForegroundObserver observer) {
        observer.onForeground(true);
    }

    public void stop() {
        // Foreground is fixed for the lifetime of the offline probe.
    }
}
