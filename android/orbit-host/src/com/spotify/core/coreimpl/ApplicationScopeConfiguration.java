package com.spotify.core.coreimpl;

public final class ApplicationScopeConfiguration {
    // Orbit reads these fields directly through JNI.
    private final String cachePath;
    private final String settingsPath;
    private final boolean enablePerformanceTracing = false;
    private final String performanceTracingLogsPath = null;

    public ApplicationScopeConfiguration(String cachePath, String settingsPath) {
        this.cachePath = cachePath;
        this.settingsPath = settingsPath;
    }
}
