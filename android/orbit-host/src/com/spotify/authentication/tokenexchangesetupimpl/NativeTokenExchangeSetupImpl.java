package com.spotify.authentication.tokenexchangesetupimpl;

import com.spotify.authentication.accountssetup.NativeAccountsSetup;
import com.spotify.authentication.oauthsetup.NativeOAuthSetup;
import com.spotify.authentication.tokenexchangesetup.NativeTokenExchangeSetup;
import com.spotify.concurrency.async.NativeTimerManagerThread;
import com.spotify.connectivity.NativeAuthenticatedScopeAPI;
import com.spotify.cosmos.cosmosimpl.NativeRouter;

public final class NativeTokenExchangeSetupImpl implements NativeTokenExchangeSetup {
    private long nThis;

    private NativeTokenExchangeSetupImpl() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeTokenExchangeSetupImpl create(TokenExchangeConfiguration config,
            NativeAuthenticatedScopeAPI scope, NativeAccountsSetup accounts, NativeOAuthSetup oauth,
            NativeTimerManagerThread thread, NativeRouter router);
    public native void destroy();
}
