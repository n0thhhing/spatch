package com.spotify.base.java.logging;

import android.util.Log;

public final class Logger {
    private Logger() {}

    public static void core(int level, boolean breadcrumb, String file, int line, String message) {
        Log.d("SpatchOrbitNative", file + ':' + line + ' ' + message);
    }
}
