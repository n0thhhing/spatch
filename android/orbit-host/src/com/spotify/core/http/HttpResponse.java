package com.spotify.core.http;

// Hand-written: the delegate constructs this and Orbit reads getStatus/getUrl/getHeaders through JNI.
public final class HttpResponse {
    private final int status;
    private final String url;
    private final String headers;

    public HttpResponse(int status, String url, String headers) {
        this.status = status;
        this.url = url;
        this.headers = headers;
    }

    public int getStatus() { return status; }
    public String getUrl() { return url; }
    public String getHeaders() { return headers; }
}
