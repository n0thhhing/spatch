package spatch.orbit;

import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.ObservableEmitter;
import io.reactivex.rxjava3.core.Single;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

// Spotify's WebSocketClient service (p/na5 over p/ma5) for the core's dealer and pubsub connections: "connect"
// streams WebSocketEvent messages, "sendText" / "sendBinary" / "disconnect" act on the open socket. Errors are
// reported as events, never through onError, which the core's observer turns into an abort.
final class HostWebSocket implements Transport {
    private static final String TAG = "SpatchOrbit";

    private final NativeTimerManagerThreadImpl thread;
    private volatile WebSocketClient.Holder current;
    private volatile boolean closed;

    HostWebSocket(NativeTimerManagerThreadImpl thread) { this.thread = thread; }

    void close() {
        closed = true;
        WebSocketClient.Holder holder = current;
        current = null;
        if (holder != null) cancel(holder);
    }

    @Override public Observable<byte[]> callStream(String service, String method, byte[] payload) {
        if (!"connect".equals(method)) return Observable.never();
        return Observable.create(emitter -> connect(emitter, payload));
    }

    @Override public byte[] callSync(String service, String method, byte[] payload) {
        WebSocketClient.Holder holder = current;
        WebSocketClient client = holder == null ? null : holder.client;
        switch (method) {
            case "sendText":
                return sent(client != null && client.sendText(new String(field1(payload), StandardCharsets.UTF_8)));
            case "sendBinary":
                return sent(client != null && client.sendBinary(field1(payload)));
            case "disconnect":
                if (holder != null) cancel(holder);
                return new byte[0];
            default:
                return new byte[0];
        }
    }

    @Override public Single<byte[]> callSingle(String service, String method, byte[] payload) { return Single.never(); }

    /** WebSocketConnectRequest{1: url, 2: access token, 3: disable SSL verification (never honoured here)}. */
    private void connect(ObservableEmitter<byte[]> emitter, byte[] request) {
        if (closed) {
            emitter.onComplete();
            return;
        }
        String url = "";
        String token = "";
        ProtoFields fields = new ProtoFields(request);
        while (fields.next()) {
            if (fields.field == 1 && fields.wire == 2) url = fields.string();
            else if (fields.field == 2 && fields.wire == 2) token = fields.string();
            else fields.skip();
        }
        Map<String, String> headers = new LinkedHashMap<>();
        if (!token.isEmpty()) headers.put("Authorization", "Bearer " + token);
        headers.put("User-Agent", "music/9.2.0.2053 android/" + Build.VERSION.RELEASE);

        WebSocketClient.Holder holder = new WebSocketClient.Holder();
        current = holder;
        emitter.setCancellable(() -> cancel(holder));
        String host = url.replaceAll("^[a-z]+://([^/:?]+).*$", "$1");
        Log.i(TAG, "websocket: connecting to " + host);
        WebSocketClient.connect(url, headers, new WebSocketClient.Listener() {
            @Override public void onOpen() {
                Log.i(TAG, "websocket: connected to " + host);
                emit(emitter, new byte[]{0x08, 0x01});
            }

            @Override public void onText(String text) {
                ByteArrayOutputStream event = new ByteArrayOutputStream();
                bytesField(event, 3, text.getBytes(StandardCharsets.UTF_8));
                varintField(event, 6, SystemClock.elapsedRealtime());
                emit(emitter, event.toByteArray());
            }

            @Override public void onBinary(byte[] data) {
                ByteArrayOutputStream event = new ByteArrayOutputStream();
                bytesField(event, 4, data);
                emit(emitter, event.toByteArray());
            }

            @Override public void onClosed() {
                Log.i(TAG, "websocket: closed by " + host);
                emit(emitter, new byte[]{0x28, 0x01});
            }

            @Override public void onFailure(int status, Exception error) {
                Log.w(TAG, "websocket: " + host + " failed (" + status + "): " + error);
                // WebSocketEvent.error: 1 = upgrade unauthorized, 2 = transport failure.
                emit(emitter, new byte[]{0x10, (byte) (status == 401 ? 1 : 2)});
            }
        }, holder);
    }

    private static void cancel(WebSocketClient.Holder holder) {
        holder.cancelled = true;
        WebSocketClient client = holder.client;
        if (client != null) client.close();
    }

    /** Events reach the core on its own thread, as Spotify's observeOn(core scheduler) delivers them. */
    private void emit(ObservableEmitter<byte[]> emitter, byte[] event) {
        if (closed) return;
        thread.post(() -> {
            if (!closed && !emitter.isDisposed()) emitter.onNext(event);
        });
    }

    /** WebSocketSendResponse{1: success}. */
    private static byte[] sent(boolean success) { return success ? new byte[]{0x08, 0x01} : new byte[0]; }

    private static byte[] field1(byte[] message) {
        ProtoFields fields = new ProtoFields(message);
        while (fields.next()) {
            if (fields.field == 1 && fields.wire == 2) return fields.bytes();
            fields.skip();
        }
        return new byte[0];
    }

    private static void bytesField(ByteArrayOutputStream out, int field, byte[] value) {
        varint(out, (field << 3) | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
    }

    private static void varintField(ByteArrayOutputStream out, int field, long value) {
        varint(out, field << 3);
        varint(out, value);
    }

    private static void varint(ByteArrayOutputStream out, long v) {
        while ((v & ~0x7FL) != 0) { out.write((int) ((v & 0x7F) | 0x80)); v >>>= 7; }
        out.write((int) v);
    }

    /** Just enough protobuf reading for the requests above. */
    private static final class ProtoFields {
        private final byte[] b;
        private int pos;
        int field;
        int wire;

        ProtoFields(byte[] b) { this.b = b == null ? new byte[0] : b; }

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
            byte[] out = java.util.Arrays.copyOfRange(b, pos, pos + n);
            pos += n;
            return out;
        }

        String string() { return new String(bytes(), StandardCharsets.UTF_8); }

        void skip() {
            if (wire == 0) varint();
            else if (wire == 2) bytes();
            else if (wire == 1) pos += 8;
            else if (wire == 5) pos += 4;
            else throw new IllegalArgumentException("unsupported wire type " + wire);
        }
    }
}
