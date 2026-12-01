package spatch.orbit;

import android.util.Log;
import com.spotify.core.http.HttpRequest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class MockLogin5Backend {
    static final String EMAIL = "orbit-probe@example.invalid";
    static final int CODE_LENGTH = 6;
    static final String WRONG_CODE = "000000";
    private static final byte[] LOGIN_CONTEXT = "orbit-mock-login-context".getBytes(StandardCharsets.UTF_8);
    private static final byte[] INVALID_CODE_REPLY = {0x10, 1};

    private final String clientId;
    private final String deviceId;
    private int requests;

    MockLogin5Backend(String clientId, String deviceId) {
        this.clientId = clientId;
        this.deviceId = deviceId;
    }

    byte[] respond(HttpRequest request) {
        if (!"POST".equals(request.method) || !"https://login5.spotify.com/v4/login".equals(request.url)
                || request.body == null) {
            return null;
        }

        try {
            byte[] clientInfo = ProbeProto.bytes(request.body, 1);
            if (!matches(clientInfo, 1, clientId) || !matches(clientInfo, 2, deviceId)) return null;
            if (requests == 0 && new String(request.body, StandardCharsets.ISO_8859_1).contains(EMAIL)) {
                requests++;
                Log.i("SpatchOrbit", "Mock Login5 v4 handled the host email request");
                return challenge();
            }
            if (requests == 1 && Arrays.equals(ProbeProto.bytes(request.body, 2), LOGIN_CONTEXT)) {
                byte[] solution = ProbeProto.bytes(ProbeProto.bytes(request.body, 3), 1);
                if (matches(ProbeProto.bytes(solution, 2), 1, WRONG_CODE)) {
                    requests++;
                    Log.i("SpatchOrbit", "Mock Login5 v4 declined the synthetic code");
                    return INVALID_CODE_REPLY;
                }
            }
        } catch (IOException ignored) {
            // Only the two fixture requests belong to this mock.
        }
        Log.w("SpatchOrbit", "Mock Login5 refused a request outside the fixture");
        return null;
    }

    private static byte[] challenge() {
        ByteArrayOutputStream code = new ByteArrayOutputStream();
        ProbeProto.number(code, 1, 2);
        ProbeProto.number(code, 2, CODE_LENGTH);
        ProbeProto.number(code, 3, 60);
        ProbeProto.bytes(code, 5, EMAIL.getBytes(StandardCharsets.UTF_8));

        ByteArrayOutputStream challenge = new ByteArrayOutputStream();
        ProbeProto.bytes(challenge, 2, code.toByteArray());
        ByteArrayOutputStream challenges = new ByteArrayOutputStream();
        ProbeProto.bytes(challenges, 1, challenge.toByteArray());

        ByteArrayOutputStream response = new ByteArrayOutputStream();
        ProbeProto.bytes(response, 3, challenges.toByteArray());
        ProbeProto.bytes(response, 5, LOGIN_CONTEXT);
        return response.toByteArray();
    }

    private static boolean matches(byte[] message, int field, String expected) throws IOException {
        return Arrays.equals(ProbeProto.bytes(message, field), expected.getBytes(StandardCharsets.UTF_8));
    }

    int requests() {
        return requests;
    }
}
