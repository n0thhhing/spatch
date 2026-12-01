package com.spotify.cosmos.cosmosimpl;

import com.spotify.cosmos.cosmos.Lifetime;
import com.spotify.cosmos.cosmos.Request;
import com.spotify.cosmos.cosmos.ResolveCallback;

public final class NativeRouter {
    private long nThis;

    private NativeRouter() {
        initializeRouter(this);
    }

    public static native NativeRouter create();
    private static native void initializeRouter(NativeRouter router);
    public native void initializeScheduling(Scheduler scheduler);
    public native void deinitializeScheduling();
    public native Lifetime resolve(Request request, ResolveCallback callback);
    public native void destroy();
}
