package com.spotify.connectivity;

import com.spotify.concurrency.async.NativeTimerManagerThread;
import com.spotify.connectivity.auth.CredentialsStorage;
import com.spotify.connectivity.trafficsetup.NativeTrafficSetup;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperanto.Transport;
import com.spotify.fileaccess.fileio.NativeFileIO;

public final class NativeApplicationScope implements NativeApplicationScopeAPI {
    private long nThis;

    private NativeApplicationScope() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeApplicationScope create(NativeTimerManagerThread thread, NativeRouter router,
            AnalyticsDelegate analytics, ConnectionTypeProvider connectionType, ConnectivityPolicyProvider policy,
            CredentialsStorage credentials, ApplicationScopeConfiguration config, Transport remoteConfig,
            NativeTrafficSetup traffic, NativeFileIO files);
    public native Transport getNativeAuthStorageTransport();
    public native Transport getNativeHostsProviderTransport();
    public native Transport getNativeLogin5Transport();
    public native Transport getNativeTransport();
    public native void setAppState(boolean foreground, boolean active);
    public native void prepareForShutdown();
    public native void destroy();
}
