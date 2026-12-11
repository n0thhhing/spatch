package com.spotify.coremediarenderer.bridge;

import android.view.Surface;

public final class CmrBridge implements NativeCmrBridge {
    private long nThis;

    public CmrBridge() {}

    public long getNThis() {
        return nThis;
    }

    public synchronized void close() {
        if (nThis != 0) {
            destroy();
        }
    }

    public native void destroy();
    public native void nativeForgetVideoQualityPlayback(String playbackId);
    public native void nativeSetMaxVideoResolution(String playbackId, long width, long height);
    public native void nativeSetPlaybackRegistrationListener(PlaybackRegistrationListener listener);
    public native void nativeSetPlayerSurfaceSize(String playbackId, String mediaUrl, String trackUri, String trackUid, String sessionId, int width, int height, float deviceScale);
    public native void nativeSetRenderTarget(String playbackId, String mediaUrl, String trackUri, String trackUid, String sessionId, Surface surface);
    public native void nativeSetVideoQualityListener(CmrVideoQualityCallback listener);
}
