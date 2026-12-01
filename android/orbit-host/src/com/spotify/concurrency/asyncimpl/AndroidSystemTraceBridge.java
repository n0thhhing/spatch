package com.spotify.concurrency.asyncimpl;

// The core's systrace hooks; the host does not trace.
public final class AndroidSystemTraceBridge {
    private AndroidSystemTraceBridge() {}

    public static void beginAsyncSection(String name, int cookie) {}

    public static void endAsyncSection(String name, int cookie) {}

    public static void setCounter(String name, long value) {}
}
