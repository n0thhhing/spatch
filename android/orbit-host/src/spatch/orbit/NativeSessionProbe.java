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
import com.spotify.connectivity.AnalyticsDelegate;
import com.spotify.connectivity.AuthenticatedScopeConfiguration;
import com.spotify.connectivity.NativeApplicationScope;
import com.spotify.connectivity.NativeAuthenticatedScope;
import com.spotify.connectivity.auth.NativeCredentialsStorage;
import com.spotify.connectivity.auth.NativeSession;
import com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl;
import com.spotify.cosmos.cosmos.Request;
import com.spotify.cosmos.cosmos.Response;
import com.spotify.cosmos.cosmos.ResolveCallback;
import com.spotify.cosmos.cosmosimpl.NativeLifetime;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperantoimpl.NativeTransport;
import com.spotify.fileaccess.fileio.NativeFileIO;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class NativeSessionProbe {
    private static final String HOST_ATTRIBUTE_KEY = "spatch.host";
    private static final String HOST_ATTRIBUTE_VALUE = "orbit-fixture";

    private NativeSessionProbe() {}

    static String run(NativeTimerManagerThreadImpl thread, NativeRouter router, NativeApplicationScope scope,
            Login5Configuration config, byte[] result, NativeCredentialsStorage storage,
            AuthenticatedScopeConfiguration authConfig, AnalyticsDelegate analytics, NativeFileIO files) throws Exception {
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
                return verifySession(thread, router, scope, credentials, oauth, config.deviceId, storage,
                        authConfig, analytics, files);
            } finally {
                runOnCore(thread, oauth::destroy);
            }
        } finally {
            runOnCore(thread, login::destroy);
        }
    }

    private static String verifySession(NativeTimerManagerThreadImpl thread, NativeRouter router,
            NativeApplicationScope scope, UnencryptedCredentials credentials, NativeOAuthSetupImpl oauth, String deviceId,
            NativeCredentialsStorage storage, AuthenticatedScopeConfiguration authConfig, AnalyticsDelegate analytics,
            NativeFileIO files) throws Exception {
        // Orbit returns null when the product attributes map is empty.
        NativeSession session = Objects.requireNonNull(onCore(thread, () -> NativeSession.createNativeSessionWithoutAp(
                thread, scope, credentials, oauth, Collections.singletonMap(HOST_ATTRIBUTE_KEY, HOST_ATTRIBUTE_VALUE),
                deviceId)), "Orbit did not create the fixture session");
        try {
            runOnCore(thread, () -> {
                if (!MockLogin5Backend.USERNAME.equals(session.getCanonicalUsername())) {
                    throw new IllegalStateException("Orbit session returned an unexpected fixture user");
                }
                requireEmpty(storage);
            });
            // Orbit registers the local services without a WebSocket transport while offline.
            NativePubSubSetupV2Impl pubSub = Objects.requireNonNull(onCore(thread,
                    () -> NativePubSubSetupV2Impl.create(null, thread, oauth, scope)), "Orbit did not create pub/sub");
            try {
                NativeAuthenticatedScope authenticated = Objects.requireNonNull(onCore(thread,
                        () -> NativeAuthenticatedScope.create(thread, router, scope, session, pubSub, analytics,
                                authConfig, files)), "Orbit did not create the authenticated scope");
                try {
                    runOnCore(thread, () -> requireEmpty(storage));
                    String value = readProductState(thread, router);
                    runOnCore(thread, () -> requireEmpty(storage));
                    return HOST_ATTRIBUTE_KEY + "=" + value;
                } finally {
                    runOnCore(thread, authenticated::destroy);
                }
            } finally {
                runOnCore(thread, pubSub::destroy);
            }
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

    private static String readProductState(NativeTimerManagerThreadImpl thread, NativeRouter router) throws Exception {
        Request request = new Request("POST",
                "sp://esperanto/spotify.product_state.esperanto.proto.ProductState/GetValues", new byte[0]);
        CompletableFuture<Response> response = new CompletableFuture<>();
        NativeLifetime lifetime = (NativeLifetime) onCore(thread, () -> router.resolve(request, new ResolveCallback() {
            @Override public void onError(Throwable error) { response.completeExceptionally(error); }
            @Override public void onResolved(Response reply) { response.complete(reply); }
        }));
        try {
            Response reply = response.get(5, TimeUnit.SECONDS);
            if (reply.status != 200 || reply.body == null) {
                throw new IOException("ProductState/GetValues returned Cosmos status " + reply.status);
            }
            String value = ProbeProto.stringMapValue(reply.body, 1, HOST_ATTRIBUTE_KEY);
            if (!HOST_ATTRIBUTE_VALUE.equals(value)) {
                throw new IOException("ProductState/GetValues returned an unexpected fixture attribute value");
            }
            return value;
        } finally {
            if (lifetime != null) runOnCore(thread, lifetime::destroy);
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
