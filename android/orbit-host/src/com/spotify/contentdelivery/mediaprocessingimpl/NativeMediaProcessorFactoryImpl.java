package com.spotify.contentdelivery.mediaprocessingimpl;

import com.spotify.contentdelivery.mediaprocessing.CreateProcessorResult;
import com.spotify.contentdelivery.mediaprocessing.NativeMediaProcessorFactory;
import com.spotify.contentdelivery.mediaprocessing.ProcessingMode;

public final class NativeMediaProcessorFactoryImpl implements NativeMediaProcessorFactory, AutoCloseable {
    private long nThis;

    private NativeMediaProcessorFactoryImpl() {}

    @Override public void close() { if (nThis != 0) destroy(); }
    private native void destroy();
    public native CreateProcessorResult createProcessor(int format, ProcessingMode mode);
}
