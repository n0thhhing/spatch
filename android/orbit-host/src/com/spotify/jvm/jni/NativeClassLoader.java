package com.spotify.jvm.jni;

public final class NativeClassLoader {
    private NativeClassLoader() {}

    public static native void setClassLoader(ClassLoader loader);
}
