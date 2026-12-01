package com.spotify.performance.coldstartupmusicintegration;

// The core reports startup timing through these while building the authenticated scope; a throwing stub
// becomes an unhandled Java exception that the core turns into an abort, so the host drops the metrics.
public final class ColdStartupCppForwarder {
    private ColdStartupCppForwarder() {}

    public static void logColdStartupMetadata(String key, String value) {}

    public static void logCoreTimeKeeperPoint(String name, long start, long end, String extra) {}
}
