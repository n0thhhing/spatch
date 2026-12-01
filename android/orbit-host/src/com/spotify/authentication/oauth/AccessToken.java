package com.spotify.authentication.oauth;

// Hand-written so the fields exist: Orbit caches tokenType/accessToken/expiresAt field ids on this class even
// when no token is supplied. The stored-credential (login5) path passes a null instance.
public final class AccessToken {
    private long expiresAt;
    private String tokenType = "";
    private String accessToken = "";

    public AccessToken() {}
    public AccessToken(String accessToken, String tokenType, long expiresAt) {
        this.accessToken = accessToken;
        this.tokenType = tokenType;
        this.expiresAt = expiresAt;
    }
}
