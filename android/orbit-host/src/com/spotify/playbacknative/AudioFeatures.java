package com.spotify.playbacknative;

// Passed to the audio-focus callbacks, which the host does not install.
public final class AudioFeatures {
    public final int streamType;
    public final int contentType;

    private AudioFeatures(int streamType, int contentType) {
        this.streamType = streamType;
        this.contentType = contentType;
    }

    public static AudioFeatures fromCoreAudioFeatures(int streamType, int contentType) {
        return new AudioFeatures(streamType, contentType);
    }
}
