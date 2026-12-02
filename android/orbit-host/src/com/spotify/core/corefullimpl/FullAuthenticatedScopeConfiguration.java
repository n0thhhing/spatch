package com.spotify.core.corefullimpl;

import android.os.Build;
import java.util.Locale;

public final class FullAuthenticatedScopeConfiguration {
    private final String brand = Build.BRAND;
    private final String cachePath;
    private final boolean canPlay = true;
    private final String clientId;
    private final boolean connectDiscoveryEnabled = false;
    private final String deduplicationId = "";
    private final String description = "Orbit offline playback fixture";
    private final String descriptionShort = "Orbit";
    private final String deviceId;
    private final String deviceModelName = Build.MODEL;
    private final String deviceName = "Spatch Orbit";
    private final int deviceType = 3;
    private final boolean disableDeviceIdObfuscation = false;
    private final boolean enableRemoteSleepTimer = false;
    private final String locale = Locale.getDefault().toLanguageTag();
    private final String model = Build.MODEL;
    private final String nativeBundleId = "full";
    private final String settingsPath;
    private final String[] supportedContentTypes = new String[0];
    private final String versionName = "0.1";
    private final int versionNumber = 1;
    private final boolean videoRendererAvailable = false;
    private final String volatileCachePath;
    private final int volumeSteps = 32;

    public FullAuthenticatedScopeConfiguration(String clientId, String deviceId, String cachePath, String settingsPath) {
        this.clientId = clientId;
        this.deviceId = deviceId;
        this.cachePath = cachePath;
        this.settingsPath = settingsPath;
        this.volatileCachePath = cachePath;
    }
}
