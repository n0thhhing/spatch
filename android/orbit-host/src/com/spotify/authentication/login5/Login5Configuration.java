package com.spotify.authentication.login5;

public final class Login5Configuration {
    public final String clientId;
    public final String deviceId;
    private final int protocolVersion = 3;

    public Login5Configuration(String clientId, String deviceId) {
        this.clientId = clientId;
        this.deviceId = deviceId;
    }
}
