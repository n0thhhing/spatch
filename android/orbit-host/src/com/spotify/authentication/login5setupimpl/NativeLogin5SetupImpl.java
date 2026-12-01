package com.spotify.authentication.login5setupimpl;

import com.spotify.authentication.login5.Login5Configuration;
import com.spotify.authentication.login5setup.NativeLogin5Setup;
import com.spotify.concurrency.async.NativeTimerManagerThread;
import com.spotify.connectivity.NativeApplicationScopeAPI;
import com.spotify.esperanto.esperanto.Transport;

public final class NativeLogin5SetupImpl implements NativeLogin5Setup {
    private long nThis;

    private NativeLogin5SetupImpl() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeLogin5SetupImpl create(Login5Configuration config, NativeTimerManagerThread thread,
            NativeApplicationScopeAPI applicationScope);
    public native Transport getNativeTransport();
    public native void destroy();
}
