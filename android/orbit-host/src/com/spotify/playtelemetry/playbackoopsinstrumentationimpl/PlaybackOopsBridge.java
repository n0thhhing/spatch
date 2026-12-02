package com.spotify.playtelemetry.playbackoopsinstrumentationimpl;

public final class PlaybackOopsBridge {
    private PlaybackOopsBridge() {}

    public static void onPlaybackInstrumentationEvent(int event, int reason, long timestamp,
            String detail1, String detail2, String detail3, String detail4, String detail5, String detail6,
            String detail7, String detail8, String detail9, String detail10, String detail11, String detail12,
            String detail13) {
        // The fixture does not send playback telemetry.
    }
}
