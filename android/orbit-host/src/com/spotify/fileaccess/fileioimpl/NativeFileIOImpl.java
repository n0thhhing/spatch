package com.spotify.fileaccess.fileioimpl;

import com.spotify.fileaccess.fileio.NativeFileIO;

public final class NativeFileIOImpl implements NativeFileIO {
    private long nThis;

    private NativeFileIOImpl() {}

    @Override
    public long getNThis() {
        return nThis;
    }

    public static native NativeFileIO create();
    @Override public native void destroy();
}
