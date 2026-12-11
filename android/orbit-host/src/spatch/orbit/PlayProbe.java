package spatch.orbit;

import android.util.Log;
import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.disposables.Disposable;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

// Step 3: ask the core's ContextPlayer to play a URI and log the player state stream for a while.
final class PlayProbe {
    private static final String TAG = "SpatchOrbit";
    private static final String PLAYER = "spotify.player.esperanto.proto.ContextPlayer";

    private PlayProbe() {}

    static String play(Transport player, String uri) {
        byte[] reply = player.callSingle(PLAYER, "Play", playRequest(uri)).blockingGet();
        // ResponseWithReasons: field 1 is the error enum (absent means OK), field 2 the reasons text.
        String result = "Play " + uri + " -> " + (reply.length == 0 ? "OK" : printable(reply));
        Log.i(TAG, result);
        return result;
    }

    static String run(Transport player, String uri, long listenMillis) throws Exception {
        Disposable state = player.callStream(PLAYER, "GetState", new byte[0])
                .subscribe(bytes -> Log.i(TAG, "state " + bytes.length + "B " + printable(bytes)),
                        error -> Log.w(TAG, "state stream failed", error));
        Disposable errors = player.callStream(PLAYER, "GetError", new byte[0])
                .subscribe(bytes -> Log.i(TAG, "player error " + printable(bytes)),
                        error -> Log.w(TAG, "error stream failed", error));
        // Connect decides whether this device plays locally (StateResponse.should_use_local_playback).
        Disposable connect = player.callStream("spotify.connect.esperanto.proto.ConnectService", "State", new byte[0])
                .subscribe(bytes -> Log.i(TAG, "connect state " + hex(bytes) + " " + printable(bytes)),
                        error -> Log.w(TAG, "connect state failed", error));
        try {
            byte[] reply = player.callSingle(PLAYER, "Play", playRequest(uri)).blockingGet();
            // ResponseWithReasons: field 1 is the error enum (absent means OK), field 2 the reasons text.
            String result = "Play " + uri + " -> " + (reply.length == 0 ? "OK" : printable(reply));
            Log.i(TAG, result);
            Thread.sleep(listenMillis);
            return result;
        } finally {
            state.dispose();
            errors.dispose();
            connect.dispose();
        }
    }

    // PlayRequest{1: PreparePlayRequest{1: Context{3: uri, 4: "context://" + uri}, 3: PlayOrigin{1: "spatch"}},
    // 4: LoggingParams{}} — the minimum every app caller sends.
    static byte[] playRequest(String uri) {
        byte[] context = concat(string(3, uri), string(4, "context://" + uri));
        byte[] prepare = concat(message(1, context), message(3, string(1, "spatch")));
        return concat(message(1, prepare), message(4, new byte[0]));
    }

    private static byte[] string(int field, String value) {
        return message(field, value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] message(int field, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        varint(out, (field << 3) | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
        return out.toByteArray();
    }

    private static void varint(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(bytes.length, 64); i++) out.append(String.format("%02x", bytes[i]));
        return out.toString();
    }

    // Shows the readable runs (URIs, reasons) of a proto without a schema.
    private static String printable(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        StringBuilder run = new StringBuilder();
        for (byte b : bytes) {
            if (b >= 0x20 && b < 0x7F) {
                run.append((char) b);
            } else {
                if (run.length() >= 4) out.append(run).append(' ');
                run.setLength(0);
            }
        }
        if (run.length() >= 4) out.append(run);
        return out.toString().trim();
    }
}
