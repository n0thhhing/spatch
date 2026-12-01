package spatch.orbit;

import static spatch.orbit.Login5Probe.requireEmpty;
import static spatch.orbit.OrbitBoot.onCore;
import static spatch.orbit.OrbitBoot.runOnCore;

import com.spotify.authentication.credentials.UnencryptedCredentials;
import com.spotify.authentication.login5.Login5Configuration;
import com.spotify.authentication.login5setupimpl.NativeLogin5SetupImpl;
import com.spotify.authentication.oauth.AccessToken;
import com.spotify.authentication.oauthsetupimpl.Login5BackoffConfig;
import com.spotify.authentication.oauthsetupimpl.NativeOAuthSetupImpl;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.connectivity.NativeApplicationScope;
import com.spotify.connectivity.auth.NativeCredentialsStorage;
import com.spotify.connectivity.auth.NativeSession;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperanto.Transport;
import com.spotify.esperanto.esperantoimpl.NativeTransport;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;

final class NativeSessionProbe {
    private static final String HOST_ATTRIBUTE_KEY = "spatch.host";
    private static final String HOST_ATTRIBUTE_VALUE = "orbit-fixture";

    private NativeSessionProbe() {}

    static void run(NativeTimerManagerThreadImpl thread, NativeRouter router, NativeApplicationScope scope,
            Login5Configuration config, byte[] result, NativeCredentialsStorage storage) throws Exception {
        byte[] nativeToken = ProbeProto.bytes(result, 2);
        String username = new String(ProbeProto.bytes(result, 1), StandardCharsets.UTF_8);
        byte[] tokenBytes = ProbeProto.bytes(nativeToken, 1);
        long expiresAt = ProbeProto.number(ProbeProto.bytes(nativeToken, 3), 1);
        AccessToken token = new AccessToken(new String(tokenBytes, StandardCharsets.UTF_8), "Bearer", expiresAt);
        byte[] stored = ProbeProto.bytes(ProbeProto.bytes(result, 3), 2);
        UnencryptedCredentials credentials = new UnencryptedCredentials(username, ProbeProto.bytes(stored, 2));

        NativeLogin5SetupImpl login = Objects.requireNonNull(
                onCore(thread, () -> NativeLogin5SetupImpl.create(config, thread, scope)),
                "Orbit did not create the Login5 setup");
        try {
            NativeOAuthSetupImpl oauth = Objects.requireNonNull(onCore(thread, () -> NativeOAuthSetupImpl.create(
                    config, thread, login, token, credentials, router, scope, new Login5BackoffConfig(), false, false)),
                    "Orbit did not create the OAuth setup");
            try {
                verifyToken(thread, oauth, tokenBytes);
                verifySession(thread, scope, credentials, oauth, config.deviceId, storage);
            } finally {
                runOnCore(thread, oauth::destroy);
            }
        } finally {
            runOnCore(thread, login::destroy);
        }
    }

    private static void verifySession(NativeTimerManagerThreadImpl thread, NativeApplicationScope scope,
            UnencryptedCredentials credentials, NativeOAuthSetupImpl oauth, String deviceId,
            NativeCredentialsStorage storage) throws Exception {
        // Orbit returns null when the product attributes map is empty.
        NativeSession session = Objects.requireNonNull(onCore(thread, () -> NativeSession.createNativeSessionWithoutAp(
                thread, scope, credentials, oauth, Collections.singletonMap(HOST_ATTRIBUTE_KEY, HOST_ATTRIBUTE_VALUE), deviceId)),
                "Orbit did not create the fixture session");
        try {
            NativeTransport transport = onCore(thread, () -> {
                if (!MockLogin5Backend.USERNAME.equals(session.getCanonicalUsername())) {
                    throw new IllegalStateException("Orbit session returned an unexpected fixture user");
                }
                Transport internal = session.getInternalTransportToNative();
                if (!(internal instanceof NativeTransport) || !((NativeTransport) internal).isOpen()) {
                    throw new IllegalStateException("Orbit session did not open its native transport");
                }
                requireEmpty(storage);
                return (NativeTransport) internal;
            });
            ByteArrayOutputStream pair = new ByteArrayOutputStream();
            ProbeProto.bytes(pair, 1, HOST_ATTRIBUTE_KEY.getBytes(StandardCharsets.UTF_8));
            ProbeProto.bytes(pair, 2, HOST_ATTRIBUTE_VALUE.getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream productState = new ByteArrayOutputStream();
            ProbeProto.bytes(productState, 1, pair.toByteArray());
            ProbeReplies reply = new ProbeReplies();
            try {
                runOnCore(thread, () -> transport.request(reply,
                        "spotify.connectivity.auth.esperanto.proto.Session", "writeProductStateToLegacyStorage",
                        productState.toByteArray()));
                if (reply.await().length != 0) {
                    throw new IllegalStateException("Expected the session's empty product-state acknowledgment");
                }
            } finally {
                runOnCore(thread, reply::close);
            }
            runOnCore(thread, () -> requireEmpty(storage));
        } finally {
            runOnCore(thread, () -> {
                try {
                    session.prepareForShutdown();
                } finally {
                    session.destroy();
                }
            });
        }
    }

    private static void verifyToken(NativeTimerManagerThreadImpl thread, NativeOAuthSetupImpl oauth, byte[] expected)
            throws Exception {
        ProbeReplies reply = new ProbeReplies();
        try {
            runOnCore(thread, () -> ((NativeTransport) oauth.getNativeTransport()).request(reply,
                    "spotify.authentication.login5.impl.proto.AccessTokenClient", "getToken", new byte[0]));
            if (!Arrays.equals(ProbeProto.bytes(ProbeProto.onlyMessage(reply.await(), 1), 1), expected)) {
                throw new IllegalStateException("Orbit returned an unexpected fixture token");
            }
        } finally {
            runOnCore(thread, reply::close);
        }
    }
}
