package com.spotify.core.corefullimpl;

// Mirrors com.spotify.core.corefullimpl.FullAuthenticatedScopeConfiguration (9.2.0.2053). Orbit reads fields by name via JNI.
public final class FullAuthenticatedScopeConfiguration {
    private String brand = "google";  // captured
    private String cachePath;  // set at runtime
    private boolean canPlay = true;  // captured
    private String clientId = "9a8d2f0ce77a4e248bb71fefcb557637";  // captured
    private boolean connectDiscoveryEnabled = true;  // captured
    private String deduplicationId;  // captured null
    private String description = "android";  // captured
    private String descriptionShort = "android";  // captured
    private String deviceId = null;  // set at runtime from capture (device-bound, not committed)
    private String deviceModelName = "Android";  // captured
    private String deviceName = null;  // set at runtime (PII, not committed)
    private int deviceType = 3;  // captured
    private boolean disableDeviceIdObfuscation = false;  // captured
    private boolean enableRemoteSleepTimer = true;  // captured
    private String locale = "en-US";  // captured
    private String model = "Pixel 11 Pro";  // captured
    private String nativeBundleId = "full";  // captured
    private String settingsPath;  // set at runtime
    private String[] supportedContentTypes;  // captured null
    private String versionName = "9.2.0.2053";  // captured
    private int versionNumber = 920002053;  // captured
    private boolean videoRendererAvailable = true;  // captured
    private String volatileCachePath;  // captured null
    private int volumeSteps = 32;  // captured

    public FullAuthenticatedScopeConfiguration() {}

    public String getBrand() {
        return brand;
    }

    public void setBrand(String value) {
        this.brand = value;
    }

    public String getCachePath() {
        return cachePath;
    }

    public void setCachePath(String value) {
        this.cachePath = value;
    }

    public boolean getCanPlay() {
        return canPlay;
    }

    public void setCanPlay(boolean value) {
        this.canPlay = value;
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String value) {
        this.clientId = value;
    }

    public boolean getConnectDiscoveryEnabled() {
        return connectDiscoveryEnabled;
    }

    public void setConnectDiscoveryEnabled(boolean value) {
        this.connectDiscoveryEnabled = value;
    }

    public String getDeduplicationId() {
        return deduplicationId;
    }

    public void setDeduplicationId(String value) {
        this.deduplicationId = value;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String value) {
        this.description = value;
    }

    public String getDescriptionShort() {
        return descriptionShort;
    }

    public void setDescriptionShort(String value) {
        this.descriptionShort = value;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String value) {
        this.deviceId = value;
    }

    public String getDeviceModelName() {
        return deviceModelName;
    }

    public void setDeviceModelName(String value) {
        this.deviceModelName = value;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String value) {
        this.deviceName = value;
    }

    public int getDeviceType() {
        return deviceType;
    }

    public void setDeviceType(int value) {
        this.deviceType = value;
    }

    public boolean getDisableDeviceIdObfuscation() {
        return disableDeviceIdObfuscation;
    }

    public void setDisableDeviceIdObfuscation(boolean value) {
        this.disableDeviceIdObfuscation = value;
    }

    public boolean getEnableRemoteSleepTimer() {
        return enableRemoteSleepTimer;
    }

    public void setEnableRemoteSleepTimer(boolean value) {
        this.enableRemoteSleepTimer = value;
    }

    public String getLocale() {
        return locale;
    }

    public void setLocale(String value) {
        this.locale = value;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String value) {
        this.model = value;
    }

    public String getNativeBundleId() {
        return nativeBundleId;
    }

    public void setNativeBundleId(String value) {
        this.nativeBundleId = value;
    }

    public String getSettingsPath() {
        return settingsPath;
    }

    public void setSettingsPath(String value) {
        this.settingsPath = value;
    }

    public String[] getSupportedContentTypes() {
        return supportedContentTypes;
    }

    public void setSupportedContentTypes(String[] value) {
        this.supportedContentTypes = value;
    }

    public String getVersionName() {
        return versionName;
    }

    public void setVersionName(String value) {
        this.versionName = value;
    }

    public int getVersionNumber() {
        return versionNumber;
    }

    public void setVersionNumber(int value) {
        this.versionNumber = value;
    }

    public boolean getVideoRendererAvailable() {
        return videoRendererAvailable;
    }

    public void setVideoRendererAvailable(boolean value) {
        this.videoRendererAvailable = value;
    }

    public String getVolatileCachePath() {
        return volatileCachePath;
    }

    public void setVolatileCachePath(String value) {
        this.volatileCachePath = value;
    }

    public int getVolumeSteps() {
        return volumeSteps;
    }

    public void setVolumeSteps(int value) {
        this.volumeSteps = value;
    }
}
