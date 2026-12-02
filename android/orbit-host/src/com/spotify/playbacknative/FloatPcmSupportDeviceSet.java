package com.spotify.playbacknative;

import android.content.Context;

// Spotify only refuses float PCM on some Samsung builds; the host takes the non-Samsung answer the core offers.
public final class FloatPcmSupportDeviceSet {
    public FloatPcmSupportDeviceSet(Context context) {}

    public boolean isFloatPcmSupportedForOboe(boolean allowNonSamsung, boolean allowSamsungBelowAndroid12) {
        return allowNonSamsung;
    }

    // Asked by the Java AudioTrack driver; 16-bit output is always safe, so the host declines float there.
    public boolean isFloatPcmSupported() { return false; }
}
