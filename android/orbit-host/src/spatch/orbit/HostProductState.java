package spatch.orbit;

import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

// Fetches and caches the account's real Product State (AccountAttribute) map from Spotify's nebula
// attributes endpoint so Orbit sessions do not rely on a captured product-state.txt file.
final class HostProductState {
    private static final String TAG = "SpatchOrbit";
    private static final String ENDPOINT = "https://spclient.wg.spotify.com/nebula/v1/configuration/attributes";

    private HostProductState() {}

    static Map<String, String> loadCached(File cacheFile) {
        if (cacheFile == null || !cacheFile.isFile()) return new LinkedHashMap<>();
        try {
            return decodeAttributes(Files.readAllBytes(cacheFile.toPath()));
        } catch (Throwable error) {
            Log.w(TAG, "product state cache read failed", error);
            return new LinkedHashMap<>();
        }
    }

    static Map<String, String> fetchAndCache(String bearerOrToken, File cacheFile) {
        if (bearerOrToken == null || bearerOrToken.trim().isEmpty()) return new LinkedHashMap<>();
        String authHeader = bearerOrToken.startsWith("Bearer ") ? bearerOrToken : "Bearer " + bearerOrToken.trim();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Authorization", authHeader);
            conn.setRequestProperty("Accept", "application/x-protobuf");
            // Without the core's client token nebula answers with a partial map (78 of 199 attributes, no
            // "audio-quality"), and the core then caps streaming at 160 kbps.
            String clientToken = OrbitHttp.clientToken;
            if (clientToken != null) conn.setRequestProperty("client-token", clientToken);
            int status = conn.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "product state fetch returned HTTP " + status);
                return new LinkedHashMap<>();
            }
            byte[] body = readAll(conn.getInputStream());
            Map<String, String> map = decodeAttributes(body);
            if (!map.isEmpty() && cacheFile != null && clientToken != null) {
                writeAtomically(cacheFile, body);
                Log.i(TAG, "product state: fetched and cached " + map.size() + " attributes");
            }
            return map;
        } catch (Throwable error) {
            Log.w(TAG, "product state fetch failed: " + error);
            return new LinkedHashMap<>();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void writeAtomically(File target, byte[] bytes) throws IOException {
        File dir = target.getParentFile();
        if (dir != null && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Could not create " + dir);
        }
        File part = new File(target.getParentFile(), target.getName() + ".part");
        Files.write(part.toPath(), bytes);
        if (!part.renameTo(target)) {
            Files.write(target.toPath(), bytes);
            part.delete();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = stream.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    // GetAttributesResponse{1: map<string, AccountAttribute>}, where each map entry is {1: key, 2: AccountAttribute}.
    // AccountAttribute oneof value: 2 = bool_value, 3 = long_value, 4 = string_value.
    static Map<String, String> decodeAttributes(byte[] payload) {
        Map<String, String> out = new LinkedHashMap<>();
        if (payload == null || payload.length == 0) return out;
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 1 && r.wire == 2) {
                decodeEntry(r.bytes(), out);
            } else {
                r.skip();
            }
        }
        return out;
    }

    private static void decodeEntry(byte[] entryBytes, Map<String, String> out) {
        String key = null;
        String value = null;
        Reader r = new Reader(entryBytes);
        while (r.next()) {
            if (r.field == 1 && r.wire == 2) {
                key = new String(r.bytes(), StandardCharsets.UTF_8);
            } else if (r.field == 2 && r.wire == 2) {
                value = decodeAttributeValue(r.bytes());
            } else {
                r.skip();
            }
        }
        if (key != null && !key.isEmpty() && value != null) {
            out.put(key, value);
        }
    }

    private static String decodeAttributeValue(byte[] attrBytes) {
        Reader r = new Reader(attrBytes);
        while (r.next()) {
            if (r.field == 2 && r.wire == 0) {
                return r.varint() != 0 ? "1" : "0";
            } else if (r.field == 3 && r.wire == 0) {
                return Long.toString(r.varint());
            } else if (r.field == 4 && r.wire == 2) {
                return new String(r.bytes(), StandardCharsets.UTF_8);
            } else {
                r.skip();
            }
        }
        return "";
    }

    private static final class Reader {
        private final byte[] b;
        private int pos;
        int field;
        int wire;

        Reader(byte[] b) { this.b = b; }

        boolean next() {
            if (pos >= b.length) return false;
            long tag = varint();
            field = (int) (tag >>> 3);
            wire = (int) (tag & 7);
            return true;
        }

        long varint() {
            long v = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                byte x = b[pos++];
                v |= (long) (x & 0x7F) << shift;
                if ((x & 0x80) == 0) return v;
            }
            throw new IllegalArgumentException("bad varint");
        }

        byte[] bytes() {
            int n = (int) varint();
            byte[] out = Arrays.copyOfRange(b, pos, pos + n);
            pos += n;
            return out;
        }

        void skip() {
            if (wire == 0) varint();
            else if (wire == 2) {
                // Read the length first: `pos += varint()` would add it to pos as it was before the length bytes.
                int n = (int) varint();
                pos += n;
            }
            else if (wire == 1) pos += 8;
            else if (wire == 5) pos += 4;
            else throw new IllegalArgumentException("unsupported wire type " + wire);
        }
    }
}
