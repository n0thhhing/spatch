package com.spotify.cosmos.cosmos;

import java.util.LinkedHashMap;
import java.util.Map;

// The core reads these four fields directly when a request is resolved.
public final class Request {
    public static final String GET = "GET";
    public static final String POST = "POST";
    public static final String SUB = "SUB";

    private String action;
    private byte[] body;
    private Map<String, String> headers;
    private String uri;

    public Request(String action, String uri, Map<String, String> headers, byte[] body) {
        this.action = action;
        this.uri = uri;
        this.headers = headers;
        this.body = body;
    }

    public Request(String action, String uri, byte[] body) { this(action, uri, new LinkedHashMap<>(), body); }

    public String getAction() { return action; }
    public byte[] getBody() { return body; }
    public Map<String, String> getHeaders() { return headers; }
    public String getUri() { return uri; }
}
