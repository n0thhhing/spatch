package com.spotify.boombox.audiosinkimpl;

import com.spotify.boombox.audiosink.NativeAudioSinkChainFactory;

public final class NativeAudioSinkChainFactoryImpl implements NativeAudioSinkChainFactory {
    private long nThis;

    public NativeAudioSinkChainFactoryImpl() {}

    public long getNThis() {
        return nThis;
    }

    public synchronized void close() {
        if (nThis != 0) {
            destroy();
        }
    }

    public native NativeAudioSinkChainHandleImpl createNative(boolean isTalk, int sampleRate, int channelCount, boolean hasLoudness, float loudness, float truePeak);
    public native void destroy();
}
