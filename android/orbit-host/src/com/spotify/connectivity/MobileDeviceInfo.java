package com.spotify.connectivity;

// Hand-written so it carries real fields + setters; Orbit reads these by name through JNI after
// ConnectivitySdk.setMobileDeviceInfo. Field names mirror Spotify's (9.2.0.2053).
public final class MobileDeviceInfo {
    private int apiLevel;
    private Boolean desktopFormFactor = Boolean.FALSE;
    private int deviceType;
    private int screenDensityCurrent;
    private int screenDensityStable;
    private int screenHeight;
    private int screenWidth;
    private int smallestScreenWidthDp;
    private String osVersion = "";
    private String name = "";
    private String model = "";
    private String brand = "";
    private String manufacturer = "";
    private int volumeSteps = 32;
    private String cachePath = "";
    private String installerName = "";

    public void setApiLevel(int v) { apiLevel = v; }
    public void setDesktopFormFactor(Boolean v) { desktopFormFactor = v; }
    public void setDeviceType(int v) { deviceType = v; }
    public void setScreenDensityCurrent(int v) { screenDensityCurrent = v; }
    public void setScreenDensityStable(int v) { screenDensityStable = v; }
    public void setScreenHeight(int v) { screenHeight = v; }
    public void setScreenWidth(int v) { screenWidth = v; }
    public void setSmallestScreenWidthDp(int v) { smallestScreenWidthDp = v; }
    public void setOsVersion(String v) { osVersion = v; }
    public void setName(String v) { name = v; }
    public void setModel(String v) { model = v; }
    public void setBrand(String v) { brand = v; }
    public void setManufacturer(String v) { manufacturer = v; }
    public void setVolumeSteps(int v) { volumeSteps = v; }
    public void setCachePath(String v) { cachePath = v; }
    public void setInstallerName(String v) { installerName = v; }
}
