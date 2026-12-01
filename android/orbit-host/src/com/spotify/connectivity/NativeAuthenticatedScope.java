package com.spotify.connectivity;

import com.spotify.concurrency.async.NativeTimerManagerThread;
import com.spotify.connectivity.auth.NativeSession;
import com.spotify.connectivity.pubsubsetup.NativePubSubSetup;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.fileaccess.fileio.NativeFileIO;

public final class NativeAuthenticatedScope implements NativeAuthenticatedScopeAPI {
    private long nThis;

    private NativeAuthenticatedScope() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeAuthenticatedScope create(NativeTimerManagerThread thread, NativeRouter router,
            NativeApplicationScope scope, NativeSession session, NativePubSubSetup pubSub, AnalyticsDelegate analytics,
            AuthenticatedScopeConfiguration configuration, NativeFileIO files);
    public native void destroy();
}
