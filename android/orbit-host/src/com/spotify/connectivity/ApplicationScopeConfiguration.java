package com.spotify.connectivity;

import java.util.Locale;

public final class ApplicationScopeConfiguration {
    // Orbit reads these fields through JNI.
    private final String clientId;
    private final String deviceId;
    private final String cachePath;
    private final String deviceHardwareModel;
    private final String defaultHTTPUserAgent;
    private final String accesspointLanguage = Locale.getDefault().getLanguage();
    private final String clientVersionLong = "0.1";
    private final int clientRevision = 1;
    private final String contentAccessRefreshToken = null;
    private final String encryptedPersistedClientToken = null;
    private final boolean appNativeAccountsSetupLifecycle = false;
    private final boolean appNativeLogin5SetupLifecycle = false;
    private final boolean enableClientToken = false;
    private final boolean enableConnectionQualityReport = false;
    private final boolean enableOldNetworkImplementation = false;
    private final boolean enablePerformanceTracing = false;
    private final boolean enableRequestBucketCollection = false;
    private final boolean enableTrafficStatsCollection = false;
    private final boolean useGlobalRoutingDefault = false;
    private final boolean useSharedReachability = false;
    private final boolean enableIPv6 = true;
    private final int reconnectPolicy = 1;
    private final int speedTestSampleRatePercent = 0;
    private final int speedTestUrlVariant = 0;
    private final int protocolOsOverride = -1;
    private final int protocolPlatformOverride = -1;
    private final int protocolProductOverride = -1;
    private final int requestBucketingInterval = 15;
    private final int connectionQualityMaxTimerErrorMs = 100;
    private final int connectionQualityPoorLatencyThresholdMs = 250;
    private final int connectionQualityMinP90SampleCount = 6;
    private final int connectionQualityPoorTimeoutCount = 5;
    private final int connectionQualityMaxConcurrentLatencyBypass = 20;
    private final int debounceGoodToPoorThreshold = 2;
    private final int debouncePoorToGoodThreshold = 2;
    private final int debounceUnknownToPoorThreshold = 2;
    private final int debounceUnknownToGoodThreshold = 2;

    public ApplicationScopeConfiguration(String clientId, String deviceId, String cachePath,
            String deviceHardwareModel, String packageName) {
        this.clientId = clientId;
        this.deviceId = deviceId;
        this.cachePath = cachePath;
        this.deviceHardwareModel = deviceHardwareModel;
        this.defaultHTTPUserAgent = packageName;
    }
}
