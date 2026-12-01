package com.spotify.connectivity.auth;

import com.spotify.authentication.credentials.UnencryptedCredentials;
import com.spotify.authentication.oauthsetup.NativeOAuthSetup;
import com.spotify.concurrency.async.NativeTimerManagerThread;
import com.spotify.connectivity.NativeApplicationScope;
import com.spotify.esperanto.esperanto.Transport;
import java.util.Map;

public final class NativeSession implements NativeSessionAPI {
    private long nThis;

    private NativeSession() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeSession createNativeSessionWithoutAp(NativeTimerManagerThread thread,
            NativeApplicationScope scope, UnencryptedCredentials credentials, NativeOAuthSetup oauth,
            Map<String, String> productAttributes, String deviceId);
    public native String getCanonicalUsername();
    public native Transport getInternalTransportToNative();
    public native void prepareForShutdown();
    public native void destroy();
    private native void blockingLogout();
    private native void tryReconnectNow(boolean forceReconnect);
}
