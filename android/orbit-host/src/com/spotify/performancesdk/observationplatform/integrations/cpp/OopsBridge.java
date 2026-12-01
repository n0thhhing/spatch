package com.spotify.performancesdk.observationplatform.integrations.cpp;

import java.nio.ByteBuffer;

public final class OopsBridge {
    private OopsBridge() {}
    public static OopsStartedObservationView claimYieldedScenario(String arg0) {
        throw new UnsupportedOperationException("OopsBridge.claimYieldedScenario is unavailable in the Orbit load test");
    }

    public static OopsStartedTrace claimYieldedTrace(String arg0) {
        throw new UnsupportedOperationException("OopsBridge.claimYieldedTrace is unavailable in the Orbit load test");
    }

    public static boolean getInitialEnabled() {
        return false;
    }

    public static OopsCppCounter onCreateCounter(String arg0, String arg1) {
        throw new UnsupportedOperationException("OopsBridge.onCreateCounter is unavailable in the Orbit load test");
    }

    public static OopsCppGauge onCreateGauge(String arg0, String arg1) {
        throw new UnsupportedOperationException("OopsBridge.onCreateGauge is unavailable in the Orbit load test");
    }

    public static OopsCppObservableCounter onCreateObservableCounter(String arg0, String arg1, long arg2) {
        throw new UnsupportedOperationException("OopsBridge.onCreateObservableCounter is unavailable in the Orbit load test");
    }

    public static OopsCppObservableGauge onCreateObservableGauge(String arg0, String arg1, long arg2) {
        throw new UnsupportedOperationException("OopsBridge.onCreateObservableGauge is unavailable in the Orbit load test");
    }

    public static OopsCppBatchObservableInstrument onRegisterBatchMetrics(String[] arg0, String[] arg1, String[] arg2, long arg3) {
        throw new UnsupportedOperationException("OopsBridge.onRegisterBatchMetrics is unavailable in the Orbit load test");
    }

    public static void onScenarioCancelled(long arg0, long arg1) {
        throw new UnsupportedOperationException("OopsBridge.onScenarioCancelled is unavailable in the Orbit load test");
    }

    public static void onScenarioStarted(long arg0, long arg1, String arg2, long arg3) {
        throw new UnsupportedOperationException("OopsBridge.onScenarioStarted is unavailable in the Orbit load test");
    }

    public static void onScenarioStopped(long arg0, long arg1, String arg2, long arg3, long arg4, String[] arg5, String[] arg6) {
        throw new UnsupportedOperationException("OopsBridge.onScenarioStopped is unavailable in the Orbit load test");
    }

    public static void onScenarioYielded(long arg0, long arg1, String arg2, String arg3, String[] arg4, String[] arg5) {
        throw new UnsupportedOperationException("OopsBridge.onScenarioYielded is unavailable in the Orbit load test");
    }

    public static void onTraceCancelled(long arg0, long arg1) {
        throw new UnsupportedOperationException("OopsBridge.onTraceCancelled is unavailable in the Orbit load test");
    }

    public static void onTraceStarted(long arg0, long arg1, String arg2, long arg3) {
        throw new UnsupportedOperationException("OopsBridge.onTraceStarted is unavailable in the Orbit load test");
    }

    public static void onTraceStopped(long arg0, long arg1, String arg2, long arg3, long arg4, String[] arg5, long[] arg6, long[] arg7, long[] arg8, long[] arg9, String[] arg10, String[] arg11) {
        throw new UnsupportedOperationException("OopsBridge.onTraceStopped is unavailable in the Orbit load test");
    }

    public static void onTraceYielded(long arg0, long arg1, String arg2, String arg3, String[] arg4, long[] arg5, long[] arg6, long[] arg7, long[] arg8, String[] arg9, String[] arg10) {
        throw new UnsupportedOperationException("OopsBridge.onTraceYielded is unavailable in the Orbit load test");
    }

    public static void onUnregisterObservableMetric(String arg0) {
        throw new UnsupportedOperationException("OopsBridge.onUnregisterObservableMetric is unavailable in the Orbit load test");
    }

    public static void setEnabledTracesBuffer(ByteBuffer enabledTraces, long capacity) {
        // The host keeps performance tracing disabled, so the buffer stays empty.
    }

    public static native void nativeBatchCallback(long arg0, OopsCppBatchObserver arg1);

    public static native double nativePoll(long arg0, boolean[] arg1);

    public static native void nativeReleasePoll(long arg0);
}
