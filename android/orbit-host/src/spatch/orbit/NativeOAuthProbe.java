package spatch.orbit;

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
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperantoimpl.NativeTransport;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

final class NativeOAuthProbe {
    private NativeOAuthProbe() {}

    static void run(NativeTimerManagerThreadImpl thread, NativeRouter router, NativeApplicationScope scope,
            Login5Configuration config, byte[] result) throws Exception {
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
            } finally {
                runOnCore(thread, oauth::destroy);
            }
        } finally {
            runOnCore(thread, login::destroy);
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
