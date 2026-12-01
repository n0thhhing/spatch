package com.spotify.connectivity;

// Mirrors com.spotify.connectivity.ApplicationScopeConfiguration (9.2.0.2053). Orbit reads fields by name via JNI.
public final class ApplicationScopeConfiguration {
    private String accesspointLanguage = "en-US";  // captured
    private boolean appNativeAccountsSetupLifecycle = false;
    private boolean appNativeLogin5SetupLifecycle = false;
    private String cachePath;  // set at runtime
    private String clientId = "9a8d2f0ce77a4e248bb71fefcb557637";  // captured
    private int clientRevision = 0;
    private String clientVersionLong = "9.2.0.2053";  // captured
    private String contentAccessRefreshToken;
    private String defaultHTTPUserAgent;  // set at runtime
    private String deviceHardwareModel;  // set at runtime
    private String deviceId;  // set at runtime
    private boolean enableClientToken = false;  // premium path: skip client-token (librespot-style)
    private boolean enableConnectionQualityReport = false;
    private boolean enableOldNetworkImplementation = false;
    private boolean enablePerformanceTracing = false;
    private boolean enableRequestBucketCollection = false;
    private boolean enableTrafficStatsCollection = false;
    private String encryptedPersistedClientToken = null;  // captured
    private int speedTestSampleRatePercent = 0;
    private int speedTestUrlVariant = 0;
    private boolean useGlobalRoutingDefault = false;
    private boolean useSharedReachability = false;
    private boolean enableIPv6 = true;
    private int reconnectPolicy = 1;  // ReconnectPolicy.AUTOMATIC_ON_CHANGE
    private int protocolOsOverride = -1;
    private int protocolPlatformOverride = -1;
    private int protocolProductOverride = -1;
    private int requestBucketingInterval = 15;
    private int connectionQualityMaxTimerErrorMs = 100;
    private int connectionQualityPoorLatencyThresholdMs = 500;  // CtaType.CTA_NOT_INTERESTED_FIELD_NUMBER
    private int connectionQualityMinP90SampleCount = 6;
    private int connectionQualityPoorTimeoutCount = 5;
    private int connectionQualityMaxConcurrentLatencyBypass = 20;
    private int debounceGoodToPoorThreshold = 2;
    private int debouncePoorToGoodThreshold = 2;
    private int debounceUnknownToPoorThreshold = 2;
    private int debounceUnknownToGoodThreshold = 2;

    public ApplicationScopeConfiguration() {}

    public String getAccesspointLanguage() {
        return accesspointLanguage;
    }

    public void setAccesspointLanguage(String value) {
        this.accesspointLanguage = value;
    }

    public boolean getAppNativeAccountsSetupLifecycle() {
        return appNativeAccountsSetupLifecycle;
    }

    public void setAppNativeAccountsSetupLifecycle(boolean value) {
        this.appNativeAccountsSetupLifecycle = value;
    }

    public boolean getAppNativeLogin5SetupLifecycle() {
        return appNativeLogin5SetupLifecycle;
    }

    public void setAppNativeLogin5SetupLifecycle(boolean value) {
        this.appNativeLogin5SetupLifecycle = value;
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

    public int getClientRevision() {
        return clientRevision;
    }

    public void setClientRevision(int value) {
        this.clientRevision = value;
    }

    public String getClientVersionLong() {
        return clientVersionLong;
    }

    public void setClientVersionLong(String value) {
        this.clientVersionLong = value;
    }

    public String getContentAccessRefreshToken() {
        return contentAccessRefreshToken;
    }

    public void setContentAccessRefreshToken(String value) {
        this.contentAccessRefreshToken = value;
    }

    public String getDefaultHTTPUserAgent() {
        return defaultHTTPUserAgent;
    }

    public void setDefaultHTTPUserAgent(String value) {
        this.defaultHTTPUserAgent = value;
    }

    public String getDeviceHardwareModel() {
        return deviceHardwareModel;
    }

    public void setDeviceHardwareModel(String value) {
        this.deviceHardwareModel = value;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String value) {
        this.deviceId = value;
    }

    public boolean getEnableClientToken() {
        return enableClientToken;
    }

    public void setEnableClientToken(boolean value) {
        this.enableClientToken = value;
    }

    public boolean getEnableConnectionQualityReport() {
        return enableConnectionQualityReport;
    }

    public void setEnableConnectionQualityReport(boolean value) {
        this.enableConnectionQualityReport = value;
    }

    public boolean getEnableOldNetworkImplementation() {
        return enableOldNetworkImplementation;
    }

    public void setEnableOldNetworkImplementation(boolean value) {
        this.enableOldNetworkImplementation = value;
    }

    public boolean getEnablePerformanceTracing() {
        return enablePerformanceTracing;
    }

    public void setEnablePerformanceTracing(boolean value) {
        this.enablePerformanceTracing = value;
    }

    public boolean getEnableRequestBucketCollection() {
        return enableRequestBucketCollection;
    }

    public void setEnableRequestBucketCollection(boolean value) {
        this.enableRequestBucketCollection = value;
    }

    public boolean getEnableTrafficStatsCollection() {
        return enableTrafficStatsCollection;
    }

    public void setEnableTrafficStatsCollection(boolean value) {
        this.enableTrafficStatsCollection = value;
    }

    public String getEncryptedPersistedClientToken() {
        return encryptedPersistedClientToken;
    }

    public void setEncryptedPersistedClientToken(String value) {
        this.encryptedPersistedClientToken = value;
    }

    public int getSpeedTestSampleRatePercent() {
        return speedTestSampleRatePercent;
    }

    public void setSpeedTestSampleRatePercent(int value) {
        this.speedTestSampleRatePercent = value;
    }

    public int getSpeedTestUrlVariant() {
        return speedTestUrlVariant;
    }

    public void setSpeedTestUrlVariant(int value) {
        this.speedTestUrlVariant = value;
    }

    public boolean getUseGlobalRoutingDefault() {
        return useGlobalRoutingDefault;
    }

    public void setUseGlobalRoutingDefault(boolean value) {
        this.useGlobalRoutingDefault = value;
    }

    public boolean getUseSharedReachability() {
        return useSharedReachability;
    }

    public void setUseSharedReachability(boolean value) {
        this.useSharedReachability = value;
    }

    public boolean getEnableIPv6() {
        return enableIPv6;
    }

    public void setEnableIPv6(boolean value) {
        this.enableIPv6 = value;
    }

    public int getReconnectPolicy() {
        return reconnectPolicy;
    }

    public void setReconnectPolicy(int value) {
        this.reconnectPolicy = value;
    }

    public int getProtocolOsOverride() {
        return protocolOsOverride;
    }

    public void setProtocolOsOverride(int value) {
        this.protocolOsOverride = value;
    }

    public int getProtocolPlatformOverride() {
        return protocolPlatformOverride;
    }

    public void setProtocolPlatformOverride(int value) {
        this.protocolPlatformOverride = value;
    }

    public int getProtocolProductOverride() {
        return protocolProductOverride;
    }

    public void setProtocolProductOverride(int value) {
        this.protocolProductOverride = value;
    }

    public int getRequestBucketingInterval() {
        return requestBucketingInterval;
    }

    public void setRequestBucketingInterval(int value) {
        this.requestBucketingInterval = value;
    }

    public int getConnectionQualityMaxTimerErrorMs() {
        return connectionQualityMaxTimerErrorMs;
    }

    public void setConnectionQualityMaxTimerErrorMs(int value) {
        this.connectionQualityMaxTimerErrorMs = value;
    }

    public int getConnectionQualityPoorLatencyThresholdMs() {
        return connectionQualityPoorLatencyThresholdMs;
    }

    public void setConnectionQualityPoorLatencyThresholdMs(int value) {
        this.connectionQualityPoorLatencyThresholdMs = value;
    }

    public int getConnectionQualityMinP90SampleCount() {
        return connectionQualityMinP90SampleCount;
    }

    public void setConnectionQualityMinP90SampleCount(int value) {
        this.connectionQualityMinP90SampleCount = value;
    }

    public int getConnectionQualityPoorTimeoutCount() {
        return connectionQualityPoorTimeoutCount;
    }

    public void setConnectionQualityPoorTimeoutCount(int value) {
        this.connectionQualityPoorTimeoutCount = value;
    }

    public int getConnectionQualityMaxConcurrentLatencyBypass() {
        return connectionQualityMaxConcurrentLatencyBypass;
    }

    public void setConnectionQualityMaxConcurrentLatencyBypass(int value) {
        this.connectionQualityMaxConcurrentLatencyBypass = value;
    }

    public int getDebounceGoodToPoorThreshold() {
        return debounceGoodToPoorThreshold;
    }

    public void setDebounceGoodToPoorThreshold(int value) {
        this.debounceGoodToPoorThreshold = value;
    }

    public int getDebouncePoorToGoodThreshold() {
        return debouncePoorToGoodThreshold;
    }

    public void setDebouncePoorToGoodThreshold(int value) {
        this.debouncePoorToGoodThreshold = value;
    }

    public int getDebounceUnknownToPoorThreshold() {
        return debounceUnknownToPoorThreshold;
    }

    public void setDebounceUnknownToPoorThreshold(int value) {
        this.debounceUnknownToPoorThreshold = value;
    }

    public int getDebounceUnknownToGoodThreshold() {
        return debounceUnknownToGoodThreshold;
    }

    public void setDebounceUnknownToGoodThreshold(int value) {
        this.debounceUnknownToGoodThreshold = value;
    }
}
