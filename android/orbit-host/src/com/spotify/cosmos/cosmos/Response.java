package com.spotify.cosmos.cosmos;

import java.util.Map;

public final class Response {
    public final int status;
    public final byte[] body;

    public Response(int status, String uri, Map<String, String> headers, byte[] body) {
        this.status = status;
        this.body = body;
    }
}
