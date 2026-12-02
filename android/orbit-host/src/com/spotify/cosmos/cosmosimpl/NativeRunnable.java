package com.spotify.cosmos.cosmosimpl;

// The core hands these to the router Scheduler's post(Runnable); each runs once and frees its native half.
public final class NativeRunnable implements Runnable {
    private long nThis;

    private NativeRunnable() {}

    public native void destroy();

    public native void internalRun();

    @Override public void run() {
        internalRun();
        destroy();
    }
}
