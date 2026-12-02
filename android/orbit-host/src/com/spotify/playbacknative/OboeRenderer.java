package com.spotify.playbacknative;

import android.util.Log;

// The core renders PCM itself through Oboe/AAudio and only reports lifecycle events here.
public final class OboeRenderer {
    private static final String TAG = "SpatchOrbit";

    public OboeRenderer() {}

    public void onAudioTrackCreated() { Log.i(TAG, "audio: track created"); }
    public void onAudioTrackDestroyed() { Log.i(TAG, "audio: track destroyed"); }
    public void onPaused(boolean paused) { Log.i(TAG, "audio: paused=" + paused); }
    public void onFlushStart() {}
    public void onFlushComplete() {}
    public void onRouteChanged(int deviceId) { Log.i(TAG, "audio: route " + deviceId); }
    public void onAudioSessionIdChanged(int sessionId) { Log.i(TAG, "audio: session " + sessionId); }
}
