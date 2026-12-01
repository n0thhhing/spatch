package com.spotify.core.http;

// The native-callback face of NativeHttpConnection, declared so a delegate can report a response back to the
// core. Exactly the methods NativeHttpConnection already exports as JNI natives.
public interface HttpConnection {
    void onHeaders(HttpResponse response);
    void onBytesAvailable(byte[] buffer, int length);
    void onComplete(boolean expectMetrics);
    void onError(int error);
    void onRedirect();
}
