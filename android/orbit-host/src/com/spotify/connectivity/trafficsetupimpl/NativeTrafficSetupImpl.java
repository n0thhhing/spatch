package com.spotify.connectivity.trafficsetupimpl;

import com.spotify.connectivity.trafficsetup.NativeTrafficSetup;
import com.spotify.esperanto.esperanto.CoroutineTransport;

// Hand-written (not generated) so it can implement NativeTrafficSetup and expose the native handle the
// interface's getNThis() returns; Orbit reads nThis directly through JNI.
public final class NativeTrafficSetupImpl implements NativeTrafficSetup {
    private long nThis;

    private NativeTrafficSetupImpl() {}

    public static native NativeTrafficSetupImpl create();
    public native void destroy();
    public native CoroutineTransport getCoroutineTransport();

    @Override public long getNThis() {
        return nThis;
    }
}
