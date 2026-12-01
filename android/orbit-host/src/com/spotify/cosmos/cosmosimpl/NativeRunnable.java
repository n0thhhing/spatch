package com.spotify.cosmos.cosmosimpl;

public final class NativeRunnable implements Runnable {
    private long nThis;

    private NativeRunnable() {}

    @Override
    public void run() {
        try {
            internalRun();
        } finally {
            destroy();
        }
    }

    private native void internalRun();
    private native void destroy();
}
