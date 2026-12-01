package com.spotify.authentication.oauth;

public final class AccessToken {
    private final String accessToken;
    private final String tokenType;
    private final long expiresAt;

    public AccessToken(String accessToken, String tokenType, long expiresAt) {
        this.accessToken = accessToken;
        this.tokenType = tokenType;
        this.expiresAt = expiresAt;
    }
}
