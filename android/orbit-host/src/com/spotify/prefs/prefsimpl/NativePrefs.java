package com.spotify.prefs.prefsimpl;

import com.spotify.prefs.prefs.Prefs;

public final class NativePrefs implements Prefs {
    private long nThis;

    private NativePrefs() {}

    public static native NativePrefs create();
    public native void destroy();
}
