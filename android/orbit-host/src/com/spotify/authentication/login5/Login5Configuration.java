package com.spotify.authentication.login5;

// Hand-written config Orbit reads by field for the login5 setup.
public final class Login5Configuration {
    private String clientId = "";
    private String deviceId = "";
    private int protocolVersion = 3;

    public void setClientId(String v) { clientId = v; }
    public void setDeviceId(String v) { deviceId = v; }
    public void setProtocolVersion(int v) { protocolVersion = v; }
}
