package com.spotify.core.http;

// Hand-written so the getters exist: Orbit constructs this (url, method, headers, body) and the delegate reads
// it. Headers are a raw byte block of CRLF-separated "Name: Value" lines.
public final class HttpRequest {
    private final String url;
    private final String method;
    private final byte[] headers;
    private final byte[] body;

    public HttpRequest(String url, String method, byte[] headers, byte[] body) {
        this.url = url;
        this.method = method;
        this.headers = headers;
        this.body = body;
    }

    public String getUrl() { return url; }
    public String getMethod() { return method; }
    public byte[] getHeaders() { return headers; }
    public byte[] getBody() { return body; }
}
