package com.spotify.performance.coldstartupmusicintegration;

public final class ColdStartupCppForwarder {
    private ColdStartupCppForwarder() {}

    public static void logColdStartupMetadata(String key, String value) {
        // The offline probe does not collect startup telemetry.
    }

    public static void logCoreTimeKeeperPoint(String point, long timestamp, long duration, String context) {
        // The offline probe does not collect startup telemetry.
    }
}
