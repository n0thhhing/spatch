package com.spotify.core.http;

public final class HttpOptions {
    public HttpOptions(long timeout, long connectTimeout, boolean followRedirects, int priority,
            int cachePolicy, boolean skipCacheStorage) {
        // The mock does not perform network I/O.
    }
}
