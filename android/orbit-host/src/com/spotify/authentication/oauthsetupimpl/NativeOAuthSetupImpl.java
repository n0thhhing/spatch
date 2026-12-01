package com.spotify.authentication.oauthsetupimpl;

import com.spotify.authentication.credentials.UnencryptedCredentials;
import com.spotify.authentication.login5.Login5Configuration;
import com.spotify.authentication.login5setup.NativeLogin5Setup;
import com.spotify.authentication.oauth.AccessToken;
import com.spotify.authentication.oauthsetup.NativeOAuthSetup;
import com.spotify.concurrency.async.NativeTimerManagerThread;
import com.spotify.connectivity.NativeApplicationScopeAPI;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperanto.Transport;

public final class NativeOAuthSetupImpl implements NativeOAuthSetup {
    private long nThis;

    private NativeOAuthSetupImpl() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeOAuthSetupImpl create(Login5Configuration config, NativeTimerManagerThread thread,
            NativeLogin5Setup loginSetup, AccessToken token, UnencryptedCredentials credentials, NativeRouter router,
            NativeApplicationScopeAPI applicationScope, Login5BackoffConfig backoff, boolean option1, boolean option2);
    public native Transport getNativeTransport();
    public native void destroy();
}
