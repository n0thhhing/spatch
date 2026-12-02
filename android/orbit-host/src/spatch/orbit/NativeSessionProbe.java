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
import com.spotify.connectivity.connectivitysdkpolicyimpl.NativeConnectivityManager;
import com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperantoimpl.NativeTransport;
import com.spotify.fileaccess.fileio.NativeFileIO;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;

final class NativeSessionProbe {
    private NativeSessionProbe() {}

    static String run(NativeTimerManagerThreadImpl thread, NativeRouter router, NativeApplicationScope scope,
            Login5Configuration config, byte[] result, NativeCredentialsStorage storage,
            AuthenticatedScopeConfiguration authConfig, AnalyticsDelegate analytics, NativeFileIO files,
            MockLogin5Backend.Account account, NativeConnectivityManager connectivity, PlaybackProbe playback) throws Exception {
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
                String first = verifySession(thread, router, scope, credentials, oauth, config.deviceId, storage,
                        authConfig, analytics, files, account.username, account.hostValue, config.clientId, connectivity, playback);
                runOnCore(thread, () -> requireEmpty(storage));
                String reopened = verifySession(thread, router, scope, credentials, oauth, config.deviceId, storage,
                        authConfig, analytics, files, account.username, account.hostValue + "-reopened", config.clientId, connectivity, null);
                return first + " and " + reopened;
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
            NativeFileIO files, String username, String hostValue, String clientId, NativeConnectivityManager connectivity,
            PlaybackProbe playback) throws Exception {
        // Orbit returns null when the product attributes map is empty.
        NativeSession session = Objects.requireNonNull(onCore(thread, () -> NativeSession.createNativeSessionWithoutAp(
                thread, scope, credentials, oauth, Collections.singletonMap(ProductStateProbe.HOST_KEY, hostValue),
                deviceId)), "Orbit did not create the fixture session");
        try {
            runOnCore(thread, () -> {
                if (!username.equals(session.getCanonicalUsername())) {
                    throw new IllegalStateException("Orbit session returned an unexpected fixture user");
                }
                requireEmpty(storage);
            });
            // Orbit registers the local services without a WebSocket transport while offline.
            NativePubSubSetupV2Impl pubSub = Objects.requireNonNull(onCore(thread,
                    () -> NativePubSubSetupV2Impl.create(null, thread, oauth, scope)), "Orbit did not create pub/sub");
            try {
                ProductStateProbe.requireRoutesAbsent(thread, router, "before the authenticated scope opened");
                NativeAuthenticatedScope authenticated = Objects.requireNonNull(onCore(thread,
                        () -> NativeAuthenticatedScope.create(thread, router, scope, session, pubSub, analytics,
                                authConfig, files)), "Orbit did not create the authenticated scope");
                String fixture;
                try {
                    runOnCore(thread, () -> requireEmpty(storage));
                    fixture = ProductStateProbe.verify(thread, router, hostValue);
                    if (playback != null) {
                        playback.run(thread, router, connectivity, scope, session, authenticated, files,
                                username, clientId, deviceId);
                    }
                    runOnCore(thread, () -> requireEmpty(storage));
                } finally {
                    runOnCore(thread, authenticated::destroy);
                }
                ProductStateProbe.requireRoutesAbsent(thread, router, "after the authenticated scope closed");
                runOnCore(thread, () -> requireEmpty(storage));
                return fixture;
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
