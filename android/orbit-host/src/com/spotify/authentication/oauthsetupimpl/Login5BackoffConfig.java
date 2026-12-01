package com.spotify.authentication.oauthsetupimpl;

public final class Login5BackoffConfig {
    public final long initialDelayMs = 500;
    public final long maxDelayMs = 60000;
    public final double multiplier = 2;
    public final double jitter = 0.25;
}
