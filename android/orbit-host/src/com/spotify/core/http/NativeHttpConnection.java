package com.spotify.core.http;

import java.util.function.Consumer;
import java.util.function.Function;
import spotify.connectivity.http.proto.ConnectionMetrics;

public final class NativeHttpConnection {
    private static volatile Mock mock;

    private long nThis;
    private final Object nativeLock = new Object();
    private boolean started;
    private boolean aborted;

    private NativeHttpConnection() {}

    public static void installMock(Consumer<Runnable> schedule, Function<HttpRequest, byte[]> respond) {
        mock = new Mock(schedule, respond);
    }

    public static void clearMock() {
        mock = null;
    }

    public void send(HttpRequest request, HttpOptions options) {
        Mock backend = mock;
        synchronized (nativeLock) {
            if (aborted) return;
            started = true;
        }
        if (backend == null) {
            deliver(request, null);
        } else {
            backend.schedule.accept(() -> deliver(request, backend));
        }
    }

    private void deliver(HttpRequest request, Mock backend) {
        synchronized (nativeLock) {
            if (aborted || nThis == 0) return;
            byte[] body = backend == null ? null : backend.respond.apply(request);
            String headers = "Content-Type: application/x-protobuf\r\nContent-Length: "
                    + (body == null ? 0 : body.length) + "\r\n";
            onHeaders(new HttpResponse(body == null ? 404 : 200, request.url, headers));
            if (body != null && !aborted && nThis != 0) onBytesAvailable(body, body.length);
            if (!aborted && nThis != 0) onComplete(false);
        }
    }

    public void abort() {
        synchronized (nativeLock) {
            aborted = true;
        }
    }

    public boolean isRequestStarted() {
        synchronized (nativeLock) {
            return started;
        }
    }

    private native void onBytesAvailable(byte[] buffer, int length);
    private native void onComplete(boolean expectMetrics);
    private native void onError(int error);
    private native void onHeaders(HttpResponse response);
    private native void onMetrics(ConnectionMetrics metrics);
    private native void onRedirect();

    private static final class Mock {
        final Consumer<Runnable> schedule;
        final Function<HttpRequest, byte[]> respond;

        Mock(Consumer<Runnable> schedule, Function<HttpRequest, byte[]> respond) {
            this.schedule = schedule;
            this.respond = respond;
        }
    }
}
