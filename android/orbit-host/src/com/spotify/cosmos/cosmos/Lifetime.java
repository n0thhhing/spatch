package com.spotify.cosmos.cosmos;

// Returned by NativeRouter.resolve; releasing it cancels the request or subscription.
public interface Lifetime {
    void release();
}
