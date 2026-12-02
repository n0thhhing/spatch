package com.spotify.coremediarenderer.bridge;

import android.view.Surface;

public final class CmrBridge implements NativeCmrBridge, AutoCloseable {
    private long nThis;

    private CmrBridge() {}

    @Override public void close() {
        if (nThis != 0) destroy();
    }

    private native void destroy();
    public native void nativeForgetVideoQualityPlayback(String playbackId);
    public native void nativeSetMaxVideoResolution(String playbackId, long width, long height);
    public native void nativeSetPlaybackRegistrationListener(PlaybackRegistrationListener listener);
    public native void nativeSetPlayerSurfaceSize(String source, String playbackId, String playerId,
            String windowId, String outputId, int width, int height, float scale);
    public native void nativeSetRenderTarget(String source, String playbackId, String playerId,
            String windowId, String outputId, Surface target);
    public native void nativeSetVideoQualityListener(CmrVideoQualityCallback listener);
}
