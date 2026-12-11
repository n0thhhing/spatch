package spatch.orbit;

import android.os.Build;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import spatch.Http;

// The host's stand-in for Spotify's RetrofitMaker: CoreBridge asks it for a SpotifyWeb and only ever calls
// toByteArray() on the replies, so each call is a plain spclient request whose raw protobuf body is handed back.
public final class HostWebgate {
    private static final String BASE = "https://spclient.wg.spotify.com/";

    public Object createWebgateService(Class<?> api, String feature) {
        return Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) return method.invoke(this, args);
            // On an IO thread, so the caller's timeout() can give up on a slow request.
            return Single.fromCallable(() -> new Message(get(method, args))).subscribeOn(Schedulers.io());
        });
    }

    /** What CoreBridge reflects on: the response body as Spotify's protobuf messages would serialize it. */
    public static final class Message {
        private final byte[] body;

        Message(byte[] body) { this.body = body; }

        public byte[] toByteArray() { return body; }
    }

    private static byte[] get(Method method, Object[] args) throws IOException {
        String bearer = OrbitHttp.bearer;
        if (bearer == null) throw new IllegalStateException("Spotify’s web connection is starting");
        String path = method.getAnnotation(Http.GET.class).value();
        StringBuilder query = new StringBuilder();
        HttpURLConnection c;
        Map<?, ?> headerMap = null;
        Annotation[][] parameters = method.getParameterAnnotations();
        for (int i = 0; i < parameters.length; i++) {
            for (Annotation a : parameters[i]) {
                if (a instanceof Http.Path) {
                    Http.Path p = (Http.Path) a;
                    String value = String.valueOf(args[i]);
                    path = path.replace("{" + p.value() + "}", p.encoded() ? value : encode(value));
                } else if (a instanceof Http.QueryMap) {
                    for (Map.Entry<?, ?> e : ((Map<?, ?>) args[i]).entrySet()) {
                        if (e.getValue() == null) continue;
                        query.append(query.length() == 0 ? '?' : '&')
                                .append(encode(String.valueOf(e.getKey()))).append('=').append(encode(String.valueOf(e.getValue())));
                    }
                } else if (a instanceof Http.HeaderMap) {
                    headerMap = (Map<?, ?>) args[i];
                }
            }
        }
        c = (HttpURLConnection) new URL(BASE + path + query).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(15_000);
        c.setRequestProperty("Authorization", bearer);
        c.setRequestProperty("App-Platform", "Android");
        c.setRequestProperty("Spotify-App-Version", "9.2.0.2053");
        c.setRequestProperty("User-Agent", "Spotify/9.2.0.2053 Android/" + Build.VERSION.SDK_INT + " (" + Build.MODEL + ")");
        c.setRequestProperty("Accept-Language", java.util.Locale.getDefault().toLanguageTag());
        Http.Headers fixed = method.getAnnotation(Http.Headers.class);
        if (fixed != null) {
            for (String line : fixed.value()) {
                int colon = line.indexOf(':');
                if (colon > 0) c.setRequestProperty(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
            }
        }
        if (headerMap != null) {
            for (Map.Entry<?, ?> e : headerMap.entrySet()) c.setRequestProperty(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
        }
        try {
            int status = c.getResponseCode();
            // Path only: query strings can carry search text.
            android.util.Log.d("SpatchOrbitHttp", "webgate GET " + status + " " + c.getURL().getPath());
            byte[] body = read(status >= 400 ? c.getErrorStream() : c.getInputStream());
            // "HTTP <status>" is what the lyrics screen looks for to tell "no lyrics" (404) from a failure.
            if (status >= 400) {
                String text = new String(body, 0, Math.min(body.length, 300), StandardCharsets.UTF_8);
                throw new IOException("HTTP " + status + " " + path + " | body: " + text);
            }
            return body;
        } finally {
            c.disconnect();
        }
    }

    private static String encode(String value) throws IOException {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
    }

    private static byte[] read(InputStream in) throws IOException {
        if (in == null) return new byte[0];
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = s.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
