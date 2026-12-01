package com.spotify.core.http;

public final class HttpRequest {
    public final String url;
    public final String method;
    public final byte[] body;

    public HttpRequest(String url, String method, byte[] headers, byte[] body) {
        this.url = url;
        this.method = method;
        this.body = body;
    }
}
