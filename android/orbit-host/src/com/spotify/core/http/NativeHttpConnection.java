package com.spotify.core.http;

// Hand-written: the generated binding only had the native response callbacks, but the core also drives the
// Java side of this class — it registers a factory, constructs one per request (which creates a delegate),
// and calls send(). onHeaders/onBytesAvailable/onComplete/onError/onMetrics/onRedirect stay native (the
// delegate calls them to hand a response back to the core).
public final class NativeHttpConnection implements HttpConnection {
    private static HttpConnectionFactory sFactory;

    private long nThis;
    private Object nativeLock = new Object();
    private final HttpConnectionDelegate delegate;

    public static void initialize(HttpConnectionFactory factory) {
        sFactory = factory;
    }

    public NativeHttpConnection() {
        delegate = sFactory.createDelegate();
    }

    public void send(HttpRequest request, HttpOptions options) {
        delegate.send(this, request, options);
    }

    public void abort() {
        delegate.abort();
    }

    public boolean isRequestStarted() {
        return delegate.isRequestStarted();
    }

    @Override public native void onBytesAvailable(byte[] buffer, int length);
    @Override public native void onComplete(boolean expectMetrics);
    @Override public native void onError(int error);
    @Override public native void onHeaders(HttpResponse response);
    public native void onMetrics(spotify.connectivity.http.proto.ConnectionMetrics metrics);
    @Override public native void onRedirect();
}
