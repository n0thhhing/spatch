package spatch.orbit;

import android.util.Log;
import com.spotify.core.http.HttpConnection;
import com.spotify.core.http.HttpConnectionDelegate;
import com.spotify.core.http.HttpConnectionFactory;
import com.spotify.core.http.HttpOptions;
import com.spotify.core.http.HttpRequest;
import com.spotify.core.http.HttpResponse;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// The HTTP client Orbit's core calls out through. NativeHttpConnection.initialize registers this factory;
// per request the core builds a NativeHttpConnection (which is the HttpConnection callback target) and calls
// delegate.send. We run the request on a worker and stream the response back through the native callbacks.
public final class OrbitHttp implements HttpConnectionFactory {
    // shortcut: the host webgate borrows the newest access token the core itself sends to Spotify; the core refreshes
    // it as it works, so it stays current while the core is busy. Upgrade to asking login5 directly if it goes stale.
    static volatile String bearer;
    static volatile String clientToken;

    private static final ExecutorService IO = Executors.newCachedThreadPool();

    @Override public HttpConnectionDelegate createDelegate() {
        return new Delegate();
    }

    private static final class Delegate implements HttpConnectionDelegate {
        private volatile boolean started;
        private volatile boolean aborted;
        private volatile HttpURLConnection connection;

        @Override public boolean isRequestStarted() { return started; }

        @Override public void abort() {
            aborted = true;
            HttpURLConnection c = connection;
            if (c != null) c.disconnect();
        }

        @Override public void send(HttpConnection conn, HttpRequest request, HttpOptions options) {
            started = true;
            IO.execute(() -> run(conn, request));
        }

        private void run(HttpConnection conn, HttpRequest request) {
            if (aborted) return;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(request.getUrl()).openConnection();
                connection = c;
                if (aborted) { c.disconnect(); return; }
                c.setRequestMethod(request.getMethod());
                applyHeaders(c, request.getHeaders());
                byte[] body = request.getBody();
                if (body != null && body.length > 0) {
                    c.setDoOutput(true);
                    try (OutputStream out = c.getOutputStream()) { out.write(body); }
                }
                int status = c.getResponseCode();
                if (aborted) return;
                // Path only: query strings can carry tokens.
                Log.d("SpatchOrbitHttp", request.getMethod() + " " + status + " " + c.getURL().getHost() + c.getURL().getPath());
                conn.onHeaders(new HttpResponse(status, request.getUrl(), formatHeaders(c)));
                InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in != null) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (aborted) { in.close(); return; }
                        conn.onBytesAvailable(buf, n);
                    }
                    in.close();
                }
                if (!aborted) conn.onComplete(false);
            } catch (Throwable error) {
                if (aborted) return;
                Log.w("SpatchOrbit", "http send failed: " + request.getUrl(), error);
                conn.onError(-1);
            }
        }

        private static void applyHeaders(HttpURLConnection c, byte[] headers) {
            // Request headers arrive in the NativeHelpers "name\0value\0" encoding (Spotify decodes them the same way).
            for (java.util.Map.Entry<String, String> header : com.spotify.jvm.jni.NativeHelpers.byteArrayToMap(headers).entrySet()) {
                c.addRequestProperty(header.getKey(), header.getValue());
                if (header.getKey().equalsIgnoreCase("Authorization") && header.getValue().startsWith("Bearer ")
                        && c.getURL().getHost().endsWith(".spotify.com")) {
                    bearer = header.getValue();
                }
                if (header.getKey().equalsIgnoreCase("client-token")) clientToken = header.getValue();
            }
        }

        // Response headers go back as OkHttp Headers.toString() text, one "Name: value" per line, as Spotify sends them.
        private static String formatHeaders(HttpURLConnection c) {
            StringBuilder out = new StringBuilder();
            for (int i = 0; ; i++) {
                String key = c.getHeaderFieldKey(i);
                String value = c.getHeaderField(i);
                if (value == null) break;
                if (key != null) out.append(key).append(": ").append(value).append('\n');
            }
            return out.toString();
        }
    }
}
