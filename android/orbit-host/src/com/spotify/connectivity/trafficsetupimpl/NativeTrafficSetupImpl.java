package com.spotify.connectivity.trafficsetupimpl;

import com.spotify.connectivity.trafficsetup.NativeTrafficSetup;
import com.spotify.esperanto.esperanto.CoroutineTransport;

public final class NativeTrafficSetupImpl implements NativeTrafficSetup {
    private long nThis;

    private NativeTrafficSetupImpl() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeTrafficSetupImpl create();
    public native CoroutineTransport getCoroutineTransport();
    public native void destroy();
}
