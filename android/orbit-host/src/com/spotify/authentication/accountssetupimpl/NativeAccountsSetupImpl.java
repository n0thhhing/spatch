package com.spotify.authentication.accountssetupimpl;

import com.spotify.authentication.accounts.AccountsConfiguration;
import com.spotify.authentication.accountssetup.NativeAccountsSetup;
import com.spotify.connectivity.NativeApplicationScopeAPI;

public final class NativeAccountsSetupImpl implements NativeAccountsSetup {
    private long nThis;

    private NativeAccountsSetupImpl() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeAccountsSetupImpl create(AccountsConfiguration config, NativeApplicationScopeAPI scope);
    public native void destroy();
}
