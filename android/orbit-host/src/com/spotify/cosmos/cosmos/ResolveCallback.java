package com.spotify.cosmos.cosmos;

// The router calls onResolved once per reply (repeatedly for a SUB request).
public interface ResolveCallback {
    void onError(Throwable throwable);

    void onResolved(Response response);
}
