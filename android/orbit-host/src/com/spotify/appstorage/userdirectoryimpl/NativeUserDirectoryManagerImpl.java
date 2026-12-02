package com.spotify.appstorage.userdirectoryimpl;

import com.spotify.appstorage.userdirectory.NativeUserDirectoryManager;

public final class NativeUserDirectoryManagerImpl implements NativeUserDirectoryManager {
    private long nThis;

    private NativeUserDirectoryManagerImpl() {}

    public long getNThis() { return nThis; }
    public native void destroy();
    public native String getCachePath();
    public native String getSettingsPath();
    public native String makeCachePath(String name);
    public native String makeSettingsPath(String name);
    public static native NativeUserDirectoryManagerImpl create(String username, String cache, String settings);
}
