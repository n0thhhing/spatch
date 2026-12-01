package com.spotify.connectivity;

// Mirrors com.spotify.connectivity.AuthenticatedScopeConfiguration (9.2.0.2053). Orbit reads fields by name via JNI.
public final class AuthenticatedScopeConfiguration {
    private boolean appNativeTokenExchangeSetupLifecycle = false;
    private String cachePath;  // set at runtime
    private String clientId = "9a8d2f0ce77a4e248bb71fefcb557637";  // captured
    private String clientVersionLong = "9.2.0.2053";  // captured
    private int dealerPingTime = 30000;  // LogLevel.NONE
    private String deviceId = null;  // set at runtime from capture (device-bound, not committed)
    private String webgateLocale = "en-US";  // captured
    private String webgateTimeZone = "America/New_York";  // captured
    private String webgateUserAgentParameterAppPlatform = "Android";  // captured
    private String webgateUserAgentParameterAppVersion = "9.2.0.2053";  // captured
    private String webgateUserAgentParameterExtraInformation = null;  // set at runtime
    private String webgateUserAgentParameterOsVersion = "37";  // captured

    public AuthenticatedScopeConfiguration() {}

    public boolean getAppNativeTokenExchangeSetupLifecycle() {
        return appNativeTokenExchangeSetupLifecycle;
    }

    public void setAppNativeTokenExchangeSetupLifecycle(boolean value) {
        this.appNativeTokenExchangeSetupLifecycle = value;
    }

    public String getCachePath() {
        return cachePath;
    }

    public void setCachePath(String value) {
        this.cachePath = value;
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String value) {
        this.clientId = value;
    }

    public String getClientVersionLong() {
        return clientVersionLong;
    }

    public void setClientVersionLong(String value) {
        this.clientVersionLong = value;
    }

    public int getDealerPingTime() {
        return dealerPingTime;
    }

    public void setDealerPingTime(int value) {
        this.dealerPingTime = value;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String value) {
        this.deviceId = value;
    }

    public String getWebgateLocale() {
        return webgateLocale;
    }

    public void setWebgateLocale(String value) {
        this.webgateLocale = value;
    }

    public String getWebgateTimeZone() {
        return webgateTimeZone;
    }

    public void setWebgateTimeZone(String value) {
        this.webgateTimeZone = value;
    }

    public String getWebgateUserAgentParameterAppPlatform() {
        return webgateUserAgentParameterAppPlatform;
    }

    public void setWebgateUserAgentParameterAppPlatform(String value) {
        this.webgateUserAgentParameterAppPlatform = value;
    }

    public String getWebgateUserAgentParameterAppVersion() {
        return webgateUserAgentParameterAppVersion;
    }

    public void setWebgateUserAgentParameterAppVersion(String value) {
        this.webgateUserAgentParameterAppVersion = value;
    }

    public String getWebgateUserAgentParameterExtraInformation() {
        return webgateUserAgentParameterExtraInformation;
    }

    public void setWebgateUserAgentParameterExtraInformation(String value) {
        this.webgateUserAgentParameterExtraInformation = value;
    }

    public String getWebgateUserAgentParameterOsVersion() {
        return webgateUserAgentParameterOsVersion;
    }

    public void setWebgateUserAgentParameterOsVersion(String value) {
        this.webgateUserAgentParameterOsVersion = value;
    }
}
