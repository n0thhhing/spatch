package com.spotify.authentication.credentials;

// Hand-written: the host constructs this from the captured stored credential and Orbit reads username/authBlob
// by field through JNI when it creates the session.
public final class UnencryptedCredentials {
    private final byte[] authBlob;
    private final String username;

    public UnencryptedCredentials(String username, byte[] authBlob) {
        this.username = username;
        this.authBlob = authBlob;
    }

    public String getUsername() { return username; }
    public byte[] getAuthBlob() { return authBlob; }
}
