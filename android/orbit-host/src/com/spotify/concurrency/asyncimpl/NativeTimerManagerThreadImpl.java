package com.spotify.concurrency.asyncimpl;

import com.spotify.concurrency.async.NativeTimerManagerThread;

public final class NativeTimerManagerThreadImpl implements NativeTimerManagerThread {
    private long nThis;

    private NativeTimerManagerThreadImpl() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeTimerManagerThreadImpl create(String threadName);
    public native void destroy();
    public native boolean isCurrentThread();
    public native void kill(int timeout);
    public native void post(Runnable task);
    public native void start();
    public native void stop();
}
