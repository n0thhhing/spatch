package com.spotify.performancesdk.observationplatform.integrations.cpp;

import java.nio.ByteBuffer;

// The core's performance metrics and traces; the host keeps them disabled and hands back inert instruments.
public final class OopsBridge {
    private OopsBridge() {}
    public static OopsStartedObservationView claimYieldedScenario(String arg0) {
        return null;
    }

    public static OopsStartedTrace claimYieldedTrace(String arg0) {
        return null;
    }

    public static boolean getInitialEnabled() {
        return false;
    }

    public static OopsCppCounter onCreateCounter(String arg0, String arg1) {
        return value -> {};
    }

    public static OopsCppGauge onCreateGauge(String arg0, String arg1) {
        return value -> {};
    }

    public static OopsCppObservableCounter onCreateObservableCounter(String arg0, String arg1, long arg2) {
        return new OopsCppObservableCounter() {};
    }

    public static OopsCppObservableGauge onCreateObservableGauge(String arg0, String arg1, long arg2) {
        return new OopsCppObservableGauge() {};
    }

    public static OopsCppBatchObservableInstrument onRegisterBatchMetrics(String[] arg0, String[] arg1, String[] arg2, long arg3) {
        return () -> {};
    }

    public static void onScenarioCancelled(long arg0, long arg1) {
    }

    public static void onScenarioStarted(long arg0, long arg1, String arg2, long arg3) {
    }

    public static void onScenarioStopped(long arg0, long arg1, String arg2, long arg3, long arg4, String[] arg5, String[] arg6) {
    }

    public static void onScenarioYielded(long arg0, long arg1, String arg2, String arg3, String[] arg4, String[] arg5) {
    }

    public static void onTraceCancelled(long arg0, long arg1) {
    }

    public static void onTraceStarted(long arg0, long arg1, String arg2, long arg3) {
    }

    public static void onTraceStopped(long arg0, long arg1, String arg2, long arg3, long arg4, String[] arg5, long[] arg6, long[] arg7, long[] arg8, long[] arg9, String[] arg10, String[] arg11) {
    }

    public static void onTraceYielded(long arg0, long arg1, String arg2, String arg3, String[] arg4, long[] arg5, long[] arg6, long[] arg7, long[] arg8, String[] arg9, String[] arg10) {
    }

    public static void onUnregisterObservableMetric(String arg0) {
    }

    public static void setEnabledTracesBuffer(ByteBuffer enabledTraces, long capacity) {
        // The host keeps performance tracing disabled, so the buffer stays empty.
    }

    public static native void nativeBatchCallback(long arg0, OopsCppBatchObserver arg1);

    public static native double nativePoll(long arg0, boolean[] arg1);

    public static native void nativeReleasePoll(long arg0);
}
