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
    private static final ExecutorService IO = Executors.newCachedThreadPool();

    @Override public HttpConnectionDelegate createDelegate() {
        return new Delegate();
    }

    private static final class Delegate implements HttpConnectionDelegate {
        private volatile boolean started;
        private volatile HttpURLConnection connection;

        @Override public boolean isRequestStarted() { return started; }

        @Override public void abort() {
            HttpURLConnection c = connection;
            if (c != null) c.disconnect();
        }

        @Override public void send(HttpConnection conn, HttpRequest request, HttpOptions options) {
            started = true;
            IO.execute(() -> run(conn, request));
        }

        private void run(HttpConnection conn, HttpRequest request) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(request.getUrl()).openConnection();
                connection = c;
                c.setRequestMethod(request.getMethod());
                applyHeaders(c, request.getHeaders());
                byte[] body = request.getBody();
                if (body != null && body.length > 0) {
                    c.setDoOutput(true);
                    try (OutputStream out = c.getOutputStream()) { out.write(body); }
                }
                int status = c.getResponseCode();
                conn.onHeaders(new HttpResponse(status, request.getUrl(), formatHeaders(c)));
                InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in != null) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) != -1) conn.onBytesAvailable(buf, n);
                    in.close();
                }
                conn.onComplete(false);
            } catch (Throwable error) {
                Log.w("SpatchOrbit", "http send failed: " + request.getUrl(), error);
                conn.onError(-1);
            }
        }

        private static void applyHeaders(HttpURLConnection c, byte[] headers) {
            if (headers == null || headers.length == 0) return;
            for (String line : new String(headers, StandardCharsets.UTF_8).split("\r\n")) {
                int colon = line.indexOf(':');
                if (colon > 0) c.addRequestProperty(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
            }
        }

        private static String formatHeaders(HttpURLConnection c) {
            StringBuilder out = new StringBuilder();
            for (int i = 0; ; i++) {
                String key = c.getHeaderFieldKey(i);
                String value = c.getHeaderField(i);
                if (value == null) break;
                if (key != null) out.append(key).append(": ").append(value).append("\r\n");
            }
            return out.toString();
        }
    }
}
