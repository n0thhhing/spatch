package com.spotify.connectivity.pubsubsetupv2impl;

import com.spotify.authentication.oauthsetup.NativeOAuthSetup;
import com.spotify.concurrency.async.NativeTimerManagerThread;
import com.spotify.connectivity.NativeApplicationScopeAPI;
import com.spotify.connectivity.auth.NativeSessionAPI;
import com.spotify.connectivity.pubsubsetup.NativePubSubSetup;
import com.spotify.esperanto.esperanto.Transport;

public final class NativePubSubSetupV2Impl implements NativePubSubSetup {
    private long nThis;

    private NativePubSubSetupV2Impl() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativePubSubSetupV2Impl create(Transport transport, NativeTimerManagerThread thread,
            NativeOAuthSetup oauth, NativeApplicationScopeAPI scope);
    private static native NativePubSubSetupV2Impl createForKids(Transport transport, NativeTimerManagerThread thread,
            NativeSessionAPI session, NativeApplicationScopeAPI scope);
    public native void destroy();
}
