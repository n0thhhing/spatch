package com.spotify.jvm.jni;

public final class NativeExceptionHandler {
    private NativeExceptionHandler() {}

    public static Throwable handleException(Throwable cause, String nativeStackTrace) {
        return new IllegalStateException(nativeStackTrace, cause);
    }
}
