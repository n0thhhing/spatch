package com.spotify.core.http;

public interface HttpConnectionDelegate {
    void send(HttpConnection connection, HttpRequest request, HttpOptions options);
    void abort();
    boolean isRequestStarted();
}
