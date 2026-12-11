package spatch.orbit;

import android.content.Context;
import android.provider.Settings;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.disposables.Disposable;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

// Persists the host's stable deviceId and wraps Orbit's AuthStorageClient Esperanto service so
// signed-in credentials survive restarts without relying on dev creds.txt files.
final class HostAuthStorage {
    private static final String SERVICE = "spotify.connectivity.auth.storage.esperanto.proto.AuthStorageClient";

    static final class StoredUser {
        final String username;
        final byte[] authBlob;

        StoredUser(String username, byte[] authBlob) {
            this.username = username;
            this.authBlob = authBlob;
        }
    }

    private HostAuthStorage() {}

    static File deviceIdFile(Context context) {
        return new File(new File(context.getNoBackupFilesDir(), "orbit-auth"), "device-id");
    }

    static File sessionFile(Context context) {
        return new File(new File(context.getNoBackupFilesDir(), "orbit-auth"), "session.bin");
    }

    static String resolveDeviceId(Context context, String override) throws IOException {
        File file = deviceIdFile(context);
        File dir = file.getParentFile();
        if (dir != null && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Could not create " + dir);
        }
        if (override != null && !override.trim().isEmpty()) {
            String clean = override.trim();
            Files.write(file.toPath(), (clean + "\n").getBytes(StandardCharsets.UTF_8));
            return clean;
        }
        if (file.isFile()) {
            String saved = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
            if (!saved.isEmpty()) return saved;
        }
        String generated = generateDeviceId(context);
        Files.write(file.toPath(), (generated + "\n").getBytes(StandardCharsets.UTF_8));
        return generated;
    }

    private static String generateDeviceId(Context context) {
        try {
            String androidId = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (androidId != null && androidId.matches("[0-9a-fA-F]{16}")) {
                return androidId.toLowerCase(Locale.ROOT);
            }
        } catch (Throwable ignored) {}
        byte[] bytes = new byte[8];
        new SecureRandom().nextBytes(bytes);
        StringBuilder hex = new StringBuilder(16);
        for (byte b : bytes) hex.append(String.format(Locale.ROOT, "%02x", b));
        return hex.toString();
    }

    static StoredUser getStoredUser(NativeTimerManagerThreadImpl thread, Transport transport, File fallbackFile)
            throws Exception {
        byte[] reply = callSingleOnCore(thread, transport, "getStoredUser", new byte[0]);
        StoredUser stored = decodeNullableStoredUserInfo(reply);
        if (stored != null) return stored;
        if (fallbackFile != null && fallbackFile.isFile()) {
            stored = decodeStoredUserInfo(Files.readAllBytes(fallbackFile.toPath()));
            if (stored != null) {
                // Re-populate Orbit's in-memory PrefsCredentialsStorage so OAuth credential rotation sees the user.
                callSingleOnCore(thread, transport, "storeUser", encodeStoredUserInfo(stored.username, stored.authBlob));
                return stored;
            }
        }
        return null;
    }

    static void storeUser(NativeTimerManagerThreadImpl thread, Transport transport, File fallbackFile,
            String username, byte[] authBlob) throws Exception {
        byte[] encoded = encodeStoredUserInfo(username, authBlob);
        callSingleOnCore(thread, transport, "storeUser", encoded);
        if (fallbackFile != null) {
            File dir = fallbackFile.getParentFile();
            if (dir != null && !dir.mkdirs() && !dir.isDirectory()) {
                throw new IOException("Could not create " + dir);
            }
            File part = new File(dir, fallbackFile.getName() + ".part");
            Files.write(part.toPath(), encoded);
            setOwnerOnly(part);
            if (!part.renameTo(fallbackFile)) {
                Files.write(fallbackFile.toPath(), encoded);
                setOwnerOnly(fallbackFile);
                part.delete();
            }
        }
    }

    private static void setOwnerOnly(File file) {
        file.setReadable(false, false);
        file.setReadable(true, true);
        file.setWritable(false, false);
        file.setWritable(true, true);
    }

    static void removeUser(NativeTimerManagerThreadImpl thread, Transport transport, File fallbackFile) throws Exception {
        if (fallbackFile != null && fallbackFile.isFile()) fallbackFile.delete();
        callSingleOnCore(thread, transport, "removeUser", new byte[0]);
    }

    private static byte[] callSingleOnCore(NativeTimerManagerThreadImpl thread, Transport transport, String method,
            byte[] payload) throws Exception {
        CompletableFuture<byte[]> future = new CompletableFuture<>();
        Disposable[] holder = new Disposable[1];
        thread.post(() -> {
            try {
                holder[0] = transport.callSingle(SERVICE, method, payload)
                        .subscribe(
                                bytes -> future.complete(bytes == null ? new byte[0] : bytes),
                                future::completeExceptionally);
            } catch (Throwable error) {
                future.completeExceptionally(error);
            }
        });
        try {
            return future.get(5, TimeUnit.SECONDS);
        } finally {
            thread.post(() -> {
                if (holder[0] != null && !holder[0].isDisposed()) holder[0].dispose();
            });
        }
    }

    // EsStoredUserInfo.StoredUserInfo{1: username, 2: EsAuthBlob.AuthBlob{2: UnencryptedStoredCredentials{1: username, 2: authBlob}}}.
    static byte[] encodeStoredUserInfo(String username, byte[] authBlob) {
        byte[] unenc = concat(bytesField(1, username.getBytes(StandardCharsets.UTF_8)), bytesField(2, authBlob));
        byte[] blob = bytesField(2, unenc);
        return concat(bytesField(1, username.getBytes(StandardCharsets.UTF_8)), bytesField(2, blob));
    }

    // EsStoredUserInfo.NullableStoredUserInfo{1: StoredUserInfo, 2: Empty}.
    static StoredUser decodeNullableStoredUserInfo(byte[] payload) {
        if (payload == null || payload.length == 0) return null;
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 1 && r.wire == 2) {
                return decodeStoredUserInfo(r.bytes());
            }
            r.skip();
        }
        return null;
    }

    static StoredUser decodeStoredUserInfo(byte[] payload) {
        if (payload == null || payload.length == 0) return null;
        String username = "";
        byte[] authBlob = null;
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 1 && r.wire == 2) {
                username = new String(r.bytes(), StandardCharsets.UTF_8);
            } else if (r.field == 2 && r.wire == 2) {
                StoredUser fromBlob = decodeAuthBlob(r.bytes());
                if (fromBlob != null) {
                    if (username.isEmpty()) username = fromBlob.username;
                    authBlob = fromBlob.authBlob;
                }
            } else {
                r.skip();
            }
        }
        if (username.isEmpty() || authBlob == null || authBlob.length == 0) return null;
        return new StoredUser(username, authBlob);
    }

    static StoredUser decodeAuthBlob(byte[] payload) {
        if (payload == null || payload.length == 0) return null;
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 2 && r.wire == 2) {
                String username = "";
                byte[] cred = null;
                Reader inner = new Reader(r.bytes());
                while (inner.next()) {
                    if (inner.field == 1 && inner.wire == 2) username = new String(inner.bytes(), StandardCharsets.UTF_8);
                    else if (inner.field == 2 && inner.wire == 2) cred = inner.bytes();
                    else inner.skip();
                }
                if (cred != null && cred.length > 0) return new StoredUser(username, cred);
            } else {
                r.skip();
            }
        }
        return null;
    }

    private static byte[] bytesField(int field, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        varint(out, (field << 3) | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
        return out.toByteArray();
    }

    private static void varint(ByteArrayOutputStream out, int v) {
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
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
