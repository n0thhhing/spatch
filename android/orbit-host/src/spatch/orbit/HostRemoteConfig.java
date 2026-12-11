package spatch.orbit;

import android.os.Build;
import android.util.Log;
import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

// The remote configuration Spotify's own app hands the core (p/ei21 over p/af31). Like the app, the host answers
// from the configuration fetched last time and fetches a fresh one after boot for the next start: the core reads
// most of these values once, while the full scope is being built.
final class HostRemoteConfig implements Transport {
    private static final String TAG = "SpatchOrbit";
    private static final String RESOLVER = "https://spclient.wg.spotify.com/remote-config-resolver/v3/configuration";
    // ResolveRequest.propertySetId as Spotify 9.2.0.2053 sends it (ResolveRequest.q()).
    private static final String PROPERTY_SET = "07fdb8c72cdd2c1086f031e28d6661e3a842ffa03e6cffe6d0114e59acb312b1";

    private final RemoteConfigValues values;

    private HostRemoteConfig(RemoteConfigValues values) { this.values = values; }

    static HostRemoteConfig load(File saved) {
        RemoteConfigValues values = RemoteConfigValues.empty();
        try {
            if (saved.isFile()) values = RemoteConfigValues.parse(Files.readAllBytes(saved.toPath()));
        } catch (IOException | RuntimeException unreadable) {
            Log.w(TAG, "remote config: saved copy unreadable, using the core's defaults", unreadable);
        }
        Log.i(TAG, "remote config: " + values.size() + " values from the last fetch");
        return new HostRemoteConfig(values);
    }

    @Override public byte[] callSync(String service, String method, byte[] payload) {
        byte[] answer = values.answer(method, payload);
        StringBuilder hex = new StringBuilder();
        for (byte b : answer) hex.append(String.format("%02x", b));
        Log.d("SpatchOrbitConfig", method + " " + new String(payload, StandardCharsets.UTF_8).replaceAll("[^\\x20-\\x7e]+", " ").trim()
                + " -> " + (answer.length == 0 ? "unset" : hex));
        return answer;
    }

    @Override public Single<byte[]> callSingle(String service, String method, byte[] payload) { return Single.never(); }

    @Override public Observable<byte[]> callStream(String service, String method, byte[] payload) { return Observable.never(); }

    /** Fetches the account's configuration once the core has a token, and saves it for the next start. */
    static void refresh(File saved) {
        new Thread(() -> {
            try {
                for (int i = 0; i < 120 && OrbitHttp.bearer == null; i++) Thread.sleep(500);
                String bearer = OrbitHttp.bearer;
                if (bearer == null) throw new IOException("no access token yet");
                byte[] response = post(bearer, request());
                RemoteConfigValues parsed = RemoteConfigValues.parse(response);
                if (parsed.size() == 0) throw new IOException("the resolver returned no values");
                File part = new File(saved.getPath() + ".part");
                try (OutputStream out = new FileOutputStream(part)) { out.write(response); }
                if (!part.renameTo(saved)) throw new IOException("can't save " + saved);
                Log.i(TAG, "remote config: fetched " + parsed.size() + " values; they apply from the next start");
            } catch (Exception failed) {
                Log.w(TAG, "remote config: fetch failed, keeping the saved copy", failed);
            }
        }, "Orbit remote config").start();
    }

    /**
     * ResolveRequest{1: propertySetId, 2: Fetch{} (BLOCKING), 11: Context{1: ContextEntry{2: policy id, 10: string |
     * 11: bool}}} with the attributes Spotify sends (p/uyk.java: client version, build type, tablet, device).
     */
    static byte[] request() {
        ByteArrayOutputStream context = new ByteArrayOutputStream();
        entry(context, "/remote-config/rc-client-version", "9.2.0.2053");
        entry(context, "/remote-config/build-type", "RELEASE");
        entry(context, "/remote-config/device-model", Build.MODEL);
        entry(context, "/remote-config/device-manufacturer", Build.MANUFACTURER);
        entry(context, "/remote-config/device-brand", Build.BRAND);
        ByteArrayOutputStream tablet = new ByteArrayOutputStream();
        field(tablet, 2, "/remote-config/device-is-tablet".getBytes(StandardCharsets.UTF_8));
        tablet.write(11 << 3);
        tablet.write(0);
        field(context, 1, tablet.toByteArray());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        field(out, 1, PROPERTY_SET.getBytes(StandardCharsets.UTF_8));
        field(out, 2, new byte[0]);
        field(out, 11, context.toByteArray());
        return out.toByteArray();
    }

    private static void entry(ByteArrayOutputStream context, String policy, String value) {
        ByteArrayOutputStream e = new ByteArrayOutputStream();
        field(e, 2, policy.getBytes(StandardCharsets.UTF_8));
        field(e, 10, value.getBytes(StandardCharsets.UTF_8));
        field(context, 1, e.toByteArray());
    }

    private static void field(ByteArrayOutputStream out, int number, byte[] value) {
        varint(out, (number << 3) | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
    }

    private static void varint(ByteArrayOutputStream out, int v) {
        while ((v & ~0x7F) != 0) { out.write((v & 0x7F) | 0x80); v >>>= 7; }
        out.write(v);
    }

    private static byte[] post(String bearer, byte[] body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(RESOLVER).openConnection();
        try {
            c.setConnectTimeout(10_000);
            c.setReadTimeout(15_000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Authorization", bearer);
            c.setRequestProperty("Content-Type", "application/protobuf");
            c.setRequestProperty("Accept", "application/protobuf");
            c.setRequestProperty("App-Platform", "Android");
            c.setRequestProperty("Spotify-App-Version", "9.2.0.2053");
            c.setRequestProperty("User-Agent", "Spotify/9.2.0.2053 Android/" + Build.VERSION.SDK_INT + " (" + Build.MODEL + ")");
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
            int status = c.getResponseCode();
            byte[] reply = read(status >= 400 ? c.getErrorStream() : c.getInputStream());
            Log.d("SpatchOrbitHttp", "remote config POST " + status + " " + c.getURL().getPath());
            if (status >= 400) {
                throw new IOException("HTTP " + status + " | body: " + new String(reply, 0, Math.min(reply.length, 300), StandardCharsets.UTF_8));
            }
            return reply;
        } finally {
            c.disconnect();
        }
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
