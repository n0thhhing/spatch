package com.spotify.boombox.audiosinkimpl;

import com.spotify.boombox.audiosink.NativeAudioSinkChainFactory;

public final class NativeAudioSinkChainFactoryImpl implements NativeAudioSinkChainFactory, AutoCloseable {
    private long nThis;

    private NativeAudioSinkChainFactoryImpl() {}

    @Override public void close() { if (nThis != 0) destroy(); }
    private native void destroy();
    public native NativeAudioSinkChainHandleImpl createNative(boolean normalize, int rate, int channels,
            boolean floatingPoint, float gain, float peak);
}
