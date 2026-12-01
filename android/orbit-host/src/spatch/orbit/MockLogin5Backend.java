package spatch.orbit;

import android.util.Log;
import com.spotify.core.http.HttpRequest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class MockLogin5Backend {
    static final int CODE_LENGTH = 6;
    static final String WRONG_CODE = "000000";
    private static final byte[] INVALID_CODE_REPLY = {0x10, 1};

    enum Account {
        FIRST("orbit-probe@example.invalid", "orbit-mock-user", "orbit-fixture", "123456"),
        SECOND("orbit-switch@example.invalid", "orbit-mock-user-two", "orbit-fixture-second-account", "654321");

        final String email;
        final String username;
        final String hostValue;
        final String acceptedCode;
        final String accessToken;
        final String storedCredential;
        final byte[] loginContext;

        Account(String email, String username, String hostValue, String acceptedCode) {
            this.email = email;
            this.username = username;
            this.hostValue = hostValue;
            this.acceptedCode = acceptedCode;
            this.accessToken = hostValue + "-access-token";
            this.storedCredential = hostValue + "-stored-credential";
            this.loginContext = (username + "-login-context").getBytes(StandardCharsets.UTF_8);
        }
    }

    private final Account account;
    private final String clientId;
    private final String deviceId;
    private int requests;

    MockLogin5Backend(Account account, String clientId, String deviceId) {
        this.account = account;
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
            if (requests == 0 && new String(request.body, StandardCharsets.ISO_8859_1).contains(account.email)) {
                requests++;
                Log.i("SpatchOrbit", "Mock Login5 v4 handled the host email request");
                return challenge();
            }
            if ((requests == 1 || requests == 2) && Arrays.equals(ProbeProto.bytes(request.body, 2), account.loginContext)) {
                byte[] solution = ProbeProto.bytes(ProbeProto.bytes(ProbeProto.bytes(request.body, 3), 1), 2);
                if (requests == 1 && matches(solution, 1, WRONG_CODE)) {
                    requests++;
                    Log.i("SpatchOrbit", "Mock Login5 v4 declined the synthetic code");
                    return INVALID_CODE_REPLY;
                }
                if (requests == 2 && matches(solution, 1, account.acceptedCode)) {
                    requests++;
                    Log.i("SpatchOrbit", "Mock Login5 v4 accepted the synthetic code");
                    return success();
                }
            }
        } catch (IOException ignored) {
            // The mock accepts only the fixture's request sequence.
        }
        Log.w("SpatchOrbit", "Mock Login5 refused a request outside the fixture");
        return null;
    }

    private byte[] challenge() {
        ByteArrayOutputStream code = new ByteArrayOutputStream();
        ProbeProto.number(code, 1, 2);
        ProbeProto.number(code, 2, CODE_LENGTH);
        ProbeProto.number(code, 3, 60);
        ProbeProto.bytes(code, 5, account.email.getBytes(StandardCharsets.UTF_8));

        ByteArrayOutputStream challenge = new ByteArrayOutputStream();
        ProbeProto.bytes(challenge, 2, code.toByteArray());
        ByteArrayOutputStream challenges = new ByteArrayOutputStream();
        ProbeProto.bytes(challenges, 1, challenge.toByteArray());

        ByteArrayOutputStream response = new ByteArrayOutputStream();
        ProbeProto.bytes(response, 3, challenges.toByteArray());
        ProbeProto.bytes(response, 5, account.loginContext);
        return response.toByteArray();
    }

    private byte[] success() {
        ByteArrayOutputStream login = new ByteArrayOutputStream();
        ProbeProto.bytes(login, 1, account.username.getBytes(StandardCharsets.UTF_8));
        ProbeProto.bytes(login, 2, account.accessToken.getBytes(StandardCharsets.UTF_8));
        ProbeProto.bytes(login, 3, account.storedCredential.getBytes(StandardCharsets.UTF_8));
        ProbeProto.number(login, 4, 60);

        ByteArrayOutputStream response = new ByteArrayOutputStream();
        ProbeProto.bytes(response, 1, login.toByteArray());
        return response.toByteArray();
    }

    private static boolean matches(byte[] message, int field, String expected) throws IOException {
        return Arrays.equals(ProbeProto.bytes(message, field), expected.getBytes(StandardCharsets.UTF_8));
    }

    int requests() {
        return requests;
    }
}
