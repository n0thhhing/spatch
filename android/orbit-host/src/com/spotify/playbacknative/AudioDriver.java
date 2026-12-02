package com.spotify.playbacknative;

import android.content.Context;

// The core flags sUsingOboe, looks up the focus callbacks (null means focus is assumed granted), and registers
// its three natives on this class. The AudioTrack fallback path is not ported: Oboe is the core's default driver.
public final class AudioDriver {
    public static volatile boolean sUsingOboe;
    private long nThis;

    public interface AudioDriverCallbacks {
        boolean requestAudioFocus(AudioFeatures features);

        void abandonAudioFocus();

        boolean maybeAbandonAudioFocus();
    }

    public AudioDriver(Context context) {}

    public AudioDriverCallbacks getAudioDriverCallbacks() { return null; }

    public native void onBufferUnderrun(int frames);

    public native void onDestroy();

    public native void onFlush();
}
