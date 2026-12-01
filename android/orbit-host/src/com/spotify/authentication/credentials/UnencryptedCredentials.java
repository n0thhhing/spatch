package com.spotify.authentication.credentials;

public final class UnencryptedCredentials {
    private final String username;
    private final byte[] authBlob;

    public UnencryptedCredentials(String username, byte[] authBlob) {
        this.username = username;
        this.authBlob = authBlob;
    }
}
