package com.spotify.cosmos.cosmos;

import java.util.Map;

// Built by the core through this constructor for every router reply.
public final class Response {
    private final int status;
    private final String uri;
    private final Map<String, String> headers;
    private final byte[] body;

    public Response(int status, String uri, Map<String, String> headers, byte[] body) {
        this.status = status;
        this.uri = uri;
        this.headers = headers;
        this.body = body;
    }

    public int getStatus() { return status; }
    public String getUri() { return uri; }
    public Map<String, String> getHeaders() { return headers; }
    public byte[] getBody() { return body; }
}
