package com.spotify.remoteconfig;

import com.spotify.esperanto.esperanto.Transport;

public final class NativeRemoteConfigImpl implements NativeRemoteConfig {
    private long nThis;

    private NativeRemoteConfigImpl() {}

    public long getNThis() { return nThis; }
    public native void destroy();
    public native Transport getTransportToNative();
    public static native NativeRemoteConfigImpl createInternal(Transport transport);
}
