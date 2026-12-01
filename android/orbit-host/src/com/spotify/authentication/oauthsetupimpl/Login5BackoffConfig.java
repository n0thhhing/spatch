package com.spotify.authentication.oauthsetupimpl;

// Hand-written with Spotify's default backoff (500ms base, 60s max, x2, 0.25 jitter); Orbit reads these fields.
public final class Login5BackoffConfig {
    private final long initialDelayMs;
    private final long maxDelayMs;
    private final double multiplier;
    private final double jitter;

    public Login5BackoffConfig() { this(500L, 60000L, 2.0d, 0.25d); }
    public Login5BackoffConfig(long initialDelayMs, long maxDelayMs, double multiplier, double jitter) {
        this.initialDelayMs = initialDelayMs;
        this.maxDelayMs = maxDelayMs;
        this.multiplier = multiplier;
        this.jitter = jitter;
    }
}
