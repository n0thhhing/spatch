package com.spotify.cosmos.cosmos;

import java.util.Collections;
import java.util.Map;

public final class Request {
    private final String action;
    private final String uri;
    private final byte[] body;
    private final Map<String, String> headers = Collections.emptyMap();

    public Request(String action, String uri, byte[] body) {
        this.action = action;
        this.uri = uri;
        this.body = body;
    }
}
