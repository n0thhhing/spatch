package com.spotify.prefs.prefsimpl;

public final class NativePrefs {
    private long nThis;

    private NativePrefs() {}

    public static native NativePrefs create();
    public native void destroy();
}
