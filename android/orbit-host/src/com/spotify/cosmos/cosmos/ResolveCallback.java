package com.spotify.cosmos.cosmos;

public interface ResolveCallback {
    void onError(Throwable error);
    void onResolved(Response response);
}
