package spatch;

import android.os.SystemClock;
import android.util.Log;
import android.util.LruCache;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Catalog details from Spotify's anonymous embed session: public song lookups, and the extended-metadata service the
 * core asks for song, album and artist details. Playlist membership still comes from the account.
 */
final class PublicTrackMetadata {
    private static final String TOKEN_URL = "https://open.spotify.com/embed/api/token";
    private static final String CLIENT_TOKEN_URL = "https://clienttoken.spotify.com/v1/clienttoken";
    private static final String METADATA_URL = "https://spclient.wg.spotify.com/extended-metadata/v0/extended-metadata";
    // The Web Player's public client id and a version it ships; the client-token service grants these a token
    // without device attestation, which it does not do for the Android client.
    private static final String WEB_CLIENT_ID = "d8a5ed958d274c2e8ee717e6a4b0971d";
    private static final String WEB_CLIENT_VERSION = "1.2.52.442.g0c6b3a5f";
    private static final String LOOKUP_URL = "https://api-partner.spotify.com/pathfinder/v1/query";
    // Spotify Web Player's persisted lookupEntities query used by its track decorator.
    private static final String QUERY = "f952da037440f694cc6925b9e3f649d39077a744c4db7dfba01cb883723f4f77";
    private static final LruCache<String, String[]> TRACKS = new LruCache<>(4096);
    private static String token, clientToken;
    private static long expiresAt, clientTokenExpiresAt, retryAt;

    public static synchronized byte[] lookup(byte[] packedUris) {
        String[] uris = PackedStrings.unpackStrings(packedUris);
        if (uris == null || uris.length > 100) return new byte[0];

        ArrayList<String> found = new ArrayList<>();
        Set<String> missing = new LinkedHashSet<>();
        for (String uri : new LinkedHashSet<>(Arrays.asList(uris))) {
            if (!uri.matches("spotify:track:[0-9A-Za-z]{22}")) continue;
            String[] cached = TRACKS.get(uri);
            if (cached == null) missing.add(uri);
            else found.addAll(Arrays.asList(cached));
        }
        if (!missing.isEmpty() && SystemClock.elapsedRealtime() >= retryAt) {
            try {
                JSONObject request = new JSONObject()
                    .put("variables", new JSONObject().put("uris", new JSONArray(missing)))
                    .put("extensions", new JSONObject().put("persistedQuery",
                        new JSONObject().put("version", 1).put("sha256Hash", QUERY)));
                JSONObject response = getJson(LOOKUP_URL, request, anonymousToken());
                if (response == null) {
                    token = null;
                    response = getJson(LOOKUP_URL, request, anonymousToken());
                }
                JSONObject data = response == null ? null : response.optJSONObject("data");
                JSONArray entries = data == null ? null : data.optJSONArray("lookupEntities");
                if (entries == null) throw new IOException("no catalog data");
                for (int i = 0; i < entries.length(); i++) {
                    String[] track = decodeTrack(entries.optJSONObject(i), missing);
                    if (track == null) continue;
                    TRACKS.put(track[2], track);
                    found.addAll(Arrays.asList(track));
                }
            } catch (IOException | JSONException failed) {
                // Stop requesting pages for a while if the catalog is unavailable or rate-limiting the app.
                retryAt = SystemClock.elapsedRealtime() + 60_000;
                Log.w("SpatchBridge", "Public track lookup failed (" + failed.getClass().getSimpleName() + ")");
            }
        }
        return PackedStrings.packStrings(found.toArray(new String[0]));
    }

    /**
     * Spotify's extended-metadata service: `request` is a serialized BatchedEntityRequest, the reply a
     * BatchedExtensionResponse. It wants a web-player session, not the app's account token, so it is asked directly with
     * the anonymous embed token and a web-player client-token. Not synchronized: only the token reads are.
     */
    static byte[] extendedMetadata(byte[] request) throws IOException, JSONException {
        byte[] reply = send(METADATA_URL, request, "application/x-protobuf", anonymousToken(), clientToken(), 15_000);
        if (reply == null) {
            forgetToken();
            reply = send(METADATA_URL, request, "application/x-protobuf", anonymousToken(), clientToken(), 15_000);
        }
        if (reply == null) throw new IOException("extended-metadata HTTP 401");
        return reply;
    }

    private static synchronized void forgetToken() {
        token = null;
    }

    /** A web-player client-token, kept for the lifetime the service grants (about two weeks). */
    static synchronized String clientToken() throws IOException, JSONException {
        long now = System.currentTimeMillis();
        if (clientToken != null && clientTokenExpiresAt > now + 60_000) return clientToken;
        byte[] id = new byte[16];
        new java.security.SecureRandom().nextBytes(id);
        StringBuilder deviceId = new StringBuilder();
        for (byte b : id) deviceId.append(String.format("%02x", b));
        JSONObject request = new JSONObject().put("client_data", new JSONObject()
            .put("client_version", WEB_CLIENT_VERSION)
            .put("client_id", WEB_CLIENT_ID)
            .put("js_sdk_data", new JSONObject()
                .put("device_brand", "unknown")
                .put("device_model", "unknown")
                .put("os", "macos")
                .put("os_version", "10.15.7")
                .put("device_id", deviceId.toString())
                .put("device_type", "computer")));
        JSONObject granted = getJson(CLIENT_TOKEN_URL, request, null);
        granted = granted == null ? null : granted.optJSONObject("granted_token");
        String value = granted == null ? "" : field(granted, "token");
        if (value.isEmpty()) throw new IOException("no client-token granted");
        long lifetime = granted.optLong("expires_after_seconds", 3600);
        clientTokenExpiresAt = now + lifetime * 1000;
        return clientToken = value;
    }

    // synchronized: lookup() already serializes on this monitor, and extendedMetadata calls this from other threads.
    static synchronized String anonymousToken() throws IOException, JSONException {
        long now = System.currentTimeMillis();
        if (token != null && expiresAt > now + 30_000) return token;
        if (SystemClock.elapsedRealtime() < retryAt) throw new IOException("anonymous token backoff");
        try {
            JSONObject session = getJson(TOKEN_URL, null, null);
            String access = field(session, "accessToken");
            if (session == null || !session.optBoolean("isAnonymous") || access.isEmpty()) {
                throw new IOException("no anonymous catalog session");
            }
            long rawExpiry = session.optLong("accessTokenExpirationTimestampMs");
            expiresAt = rawExpiry > now ? rawExpiry : now + 600_000;
            return token = access;
        } catch (IOException | JSONException failed) {
            retryAt = SystemClock.elapsedRealtime() + 60_000;
            throw failed;
        }
    }

    /** Null is returned only for a 401, so lookup can refresh an expired token once. */
    private static JSONObject getJson(String url, JSONObject body, String access) throws IOException, JSONException {
        byte[] bytes = body == null ? null : body.toString().getBytes(StandardCharsets.UTF_8);
        byte[] reply = send(url, bytes, "application/json", access, null, 4_000);
        return reply == null ? null : new JSONObject(new String(reply, StandardCharsets.UTF_8));
    }

    /** One request with redirects disabled: GET without a body, else POST. Null is returned only for a 401. */
    private static byte[] send(String url, byte[] body, String type, String access, String client, int readTimeout) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(4_000);
        connection.setReadTimeout(readTimeout);
        try {
            if (access != null) connection.setRequestProperty("Authorization", "Bearer " + access);
            if (client != null) connection.setRequestProperty("client-token", client);
            if (body != null) {
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", type);
                connection.setRequestProperty("Accept", type);
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }
            int status = connection.getResponseCode();
            if (status == 401) return null;
            if (status != 200) throw new IOException(connection.getURL().getHost() + " HTTP " + status);
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream response = new ByteArrayOutputStream()) {
                byte[] bytes = new byte[8192];
                for (int count; (count = input.read(bytes)) != -1;) {
                    if (response.size() + count > 8 * 1024 * 1024) throw new IOException("catalog response too large");
                    response.write(bytes, 0, count);
                }
                return response.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    static String[] decodeTrack(JSONObject entity, Set<String> wanted) {
        String uri = field(entity, "uri");
        if (!wanted.contains(uri)) return null;
        JSONObject typed = entity.optJSONObject("typedEntity");
        JSONObject track = typed == null ? null : typed.optJSONObject("data");
        if (!"Track".equals(field(track, "__typename"))) return null;
        String title = field(track, "name");
        if (title.isEmpty()) return null;
        JSONObject album = track.optJSONObject("albumOfTrack");
        JSONObject art = album == null ? null : album.optJSONObject("coverArt");
        JSONArray images = art == null ? null : art.optJSONArray("sources");
        String image = "";
        int width = 0;
        for (int i = 0; images != null && i < images.length(); i++) {
            JSONObject source = images.optJSONObject(i);
            String url = field(source, "url");
            if (url.startsWith("https://i.scdn.co/image/") && source.optInt("width") >= width) {
                image = url;
                width = source.optInt("width");
            }
        }

        JSONObject credits = track.optJSONObject("artists");
        JSONArray people = credits == null ? null : credits.optJSONArray("items");
        ArrayList<String> artists = new ArrayList<>();
        String artistUri = "";
        for (int i = 0; people != null && i < people.length(); i++) {
            JSONObject artist = people.optJSONObject(i);
            if (artist == null) continue;
            String name = field(artist.optJSONObject("profile"), "name");
            if (name.isEmpty()) continue;
            if (artists.isEmpty()) artistUri = field(artist, "uri");
            artists.add(name);
        }
        JSONObject duration = track.optJSONObject("duration");
        return new String[]{title, android.text.TextUtils.join(", ", artists), uri, image, field(album, "name"),
            field(album, "uri"), artistUri, duration == null ? "" : Long.toString(duration.optLong("totalMilliseconds"))};
    }

    private static String field(JSONObject object, String name) {
        Object value = object == null ? null : object.opt(name);
        return value instanceof String ? (String) value : "";
    }
}
