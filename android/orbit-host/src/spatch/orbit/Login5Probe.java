package spatch.orbit;

import static spatch.orbit.OrbitBoot.onCore;
import static spatch.orbit.OrbitBoot.runOnCore;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import com.spotify.authentication.login5.Login5Configuration;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.connectivity.AnalyticsDelegate;
import com.spotify.connectivity.ApplicationScopeConfiguration;
import com.spotify.connectivity.AuthenticatedScopeConfiguration;
import com.spotify.connectivity.ConnectionType;
import com.spotify.connectivity.ConnectivitySdk;
import com.spotify.connectivity.MobileDeviceInfo;
import com.spotify.connectivity.NativeApplicationScope;
import com.spotify.connectivity.NativeConnectionTypeProvider;
import com.spotify.connectivity.NativeConnectivityPolicyProvider;
import com.spotify.connectivity.auth.NativeCredentialsStorage;
import com.spotify.connectivity.connectivitysdkcredentialsstorage.PrefsCredentialsStorage;
import com.spotify.connectivity.connectivitysdkpolicyimpl.DefaultConnectionTypeProvider;
import com.spotify.connectivity.connectivitysdkpolicyimpl.DefaultConnectivityPolicyProvider;
import com.spotify.connectivity.connectivitysdkpolicyimpl.NativeConnectivityManager;
import com.spotify.connectivity.trafficsetupimpl.NativeTrafficSetupImpl;
import com.spotify.core.http.NativeHttpConnection;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperanto.Transport;
import com.spotify.esperanto.esperantoimpl.NativeTransport;
import com.spotify.fileaccess.fileio.NativeFileIO;
import com.spotify.prefs.prefsimpl.NativePrefs;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

final class Login5Probe {
    private static final String SERVICE = "spotify.authentication.login5.impl.proto.Login5";
    private static final String METHOD = "authenticate";
    private static final String PROCEED = "codeRequiredProceed";
    private Login5Probe() {}

    static String run(Context context, String cachePath, NativeTimerManagerThreadImpl thread, NativeRouter router,
            NativePrefs prefs, NativeFileIO files, PlaybackProbe playback) throws Exception {
        if (context.checkSelfPermission(android.Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED) {
            throw new IllegalStateException("The Login5 mock requires an app without internet permission");
        }
        String packageName = context.getPackageName();
        String clientId = UUID.nameUUIDFromBytes(packageName.getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
        String deviceId = UUID.randomUUID().toString().replace("-", "");
        ApplicationScopeConfiguration config = new ApplicationScopeConfiguration(
                clientId, deviceId, cachePath, Build.MODEL, packageName);
        AnalyticsDelegate analytics = (name, bytes) -> {
            // The probe has no event transport.
        };

        NativeConnectivityManager connectivity = onCore(thread, () -> {
            ConnectivitySdk.setMobileDeviceInfo(new MobileDeviceInfo(context.getResources(), cachePath, packageName));
            return NativeConnectivityManager.create(router, thread::post, analytics, false);
        });
        try {
            NativeTrafficSetupImpl traffic = onCore(thread, NativeTrafficSetupImpl::create);
            try {
                NativeCredentialsStorage credentials = onCore(thread, () -> PrefsCredentialsStorage.create(prefs, deviceId));
                try {
                    Login5Configuration loginConfig = new Login5Configuration(clientId, deviceId);
                    AuthenticatedScopeConfiguration authConfig = new AuthenticatedScopeConfiguration(
                            clientId, deviceId, cachePath);
                    String first = probeAccount(MockLogin5Backend.Account.FIRST, thread, router, files, analytics,
                            config, traffic, credentials, connectivity, loginConfig, authConfig, playback);
                    runOnCore(thread, () -> requireEmpty(credentials));
                    String second = probeAccount(MockLogin5Backend.Account.SECOND, thread, router, files, analytics,
                            config, traffic, credentials, connectivity, loginConfig, authConfig, null);
                    runOnCore(thread, () -> requireEmpty(credentials));
                    return first + "\n" + second + "\n"
                            + "Both mock accounts verified separate Login5, OAuth and ProductState sessions. "
                            + "SubValues cancelled cleanly, routes closed and credential storage is empty.\n"
                            + "Orbit verified the local queue, both skips, automatic advance, queue exhaustion, and playback controls, then released Android audio output.";
                } finally {
                    runOnCore(thread, credentials::destroy);
                }
            } finally {
                runOnCore(thread, traffic::destroy);
            }
        } finally {
            runOnCore(thread, connectivity::destroy);
        }
    }

    private static String probeScope(MockLogin5Backend.Account account, NativeTimerManagerThreadImpl thread,
            NativeRouter router, NativeFileIO files, AnalyticsDelegate analytics, ApplicationScopeConfiguration config,
            NativeTrafficSetupImpl traffic, NativeCredentialsStorage credentials, NativeConnectivityManager connectivity,
            Login5Configuration loginConfig, AuthenticatedScopeConfiguration authConfig, PlaybackProbe playback) throws Exception {
        NativeConnectionTypeProvider connectionType = onCore(thread, () -> DefaultConnectionTypeProvider.create(connectivity));
        try {
            NativeConnectivityPolicyProvider policy = onCore(thread, () -> DefaultConnectivityPolicyProvider.create(connectivity));
            try {
                NativeApplicationScope scope = onCore(thread, () -> NativeApplicationScope.create(thread, router, analytics,
                        connectionType, policy, credentials, config, null, traffic, files));
                try {
                    byte[] success;
                    try {
                        success = probeAuthenticate(thread, scope, credentials, account);
                    } finally {
                        runOnCore(thread, () -> {
                            connectivity.setNetworkAllowed(false);
                            connectivity.setConnectionType(ConnectionType.NONE, false);
                        });
                    }
                    return NativeSessionProbe.run(thread, router, scope, loginConfig, success,
                            credentials, authConfig, analytics, files, account, connectivity, playback);
                } finally {
                    runOnCore(thread, () -> {
                        try {
                            scope.prepareForShutdown();
                        } finally {
                            scope.destroy();
                        }
                    });
                }
            } finally {
                runOnCore(thread, policy::destroy);
            }
        } finally {
            runOnCore(thread, connectionType::destroy);
        }
    }

    private static String probeAccount(MockLogin5Backend.Account account, NativeTimerManagerThreadImpl thread,
            NativeRouter router, NativeFileIO files, AnalyticsDelegate analytics, ApplicationScopeConfiguration config,
            NativeTrafficSetupImpl traffic, NativeCredentialsStorage credentials, NativeConnectivityManager connectivity,
            Login5Configuration loginConfig, AuthenticatedScopeConfiguration authConfig, PlaybackProbe playback) throws Exception {
        MockLogin5Backend backend = new MockLogin5Backend(account, loginConfig.clientId, loginConfig.deviceId);
        NativeHttpConnection.installMock(thread::post, backend::respond);
        try {
            runOnCore(thread, () -> {
                // Orbit must reach the HTTP bridge while the Android app itself stays offline.
                connectivity.setConnectionType(ConnectionType.WLAN, false);
                connectivity.setNetworkAllowed(true);
            });
            String productState = probeScope(account, thread, router, files, analytics, config, traffic, credentials,
                    connectivity, loginConfig, authConfig, playback);
            if (backend.requests() != 3) {
                throw new IllegalStateException("Expected three mock Login5 requests, saw " + backend.requests());
            }
            return "Successive sessions for " + account.username + " emitted " + productState + ".";
        } finally {
            NativeHttpConnection.clearMock();
        }
    }

    private static byte[] probeAuthenticate(NativeTimerManagerThreadImpl thread, NativeApplicationScope scope,
            NativeCredentialsStorage credentials, MockLogin5Backend.Account account) throws Exception {
        ProbeReplies exchange = new ProbeReplies();
        byte[] success;
        try {
            NativeTransport transport = onCore(thread, () -> {
                requireEmpty(credentials);
                Transport login = scope.getNativeLogin5Transport();
                if (!(login instanceof NativeTransport)) {
                    throw new IllegalStateException("Orbit did not provide a native Login5 transport");
                }
                NativeTransport nativeLogin = (NativeTransport) login;
                nativeLogin.subscribe(exchange, SERVICE, METHOD, emailRequest(account.email));
                return nativeLogin;
            });
            byte[] challenge = ProbeProto.onlyMessage(exchange.await(), 3);
            verifyChallenge(challenge, account.email);
            byte[] challengeContext = ProbeProto.bytes(challenge, 1);
            runOnCore(thread, () -> requireEmpty(credentials));
            submitCode(thread, transport, challengeContext, MockLogin5Backend.WRONG_CODE);
            byte[] retry = ProbeProto.onlyMessage(exchange.awaitFollowup(), 3);
            verifyChallenge(retry, account.email);
            if (ProbeProto.number(ProbeProto.bytes(retry, 2), 6) != 1) {
                throw new IllegalStateException("Orbit did not advance the email-code retry count");
            }
            runOnCore(thread, () -> requireEmpty(credentials));
            submitCode(thread, transport, ProbeProto.bytes(retry, 1), account.acceptedCode);
            success = verifySuccess(exchange.awaitCompletion(), account);
        } finally {
            runOnCore(thread, exchange::close);
        }
        runOnCore(thread, () -> requireEmpty(credentials));
        return success;
    }

    private static void verifyChallenge(byte[] challenge, String email) throws IOException {
        byte[] challengeContext = ProbeProto.bytes(challenge, 1);
        byte[] code = ProbeProto.bytes(challenge, 2);
        if (ProbeProto.bytes(challengeContext, 1).length == 0 || ProbeProto.number(code, 1) != 2
                || ProbeProto.number(code, 2) != MockLogin5Backend.CODE_LENGTH
                || !email.equals(new String(ProbeProto.bytes(code, 7), StandardCharsets.UTF_8))) {
            throw new IllegalStateException("Orbit returned an unexpected email-code challenge");
        }
    }

    private static void submitCode(NativeTimerManagerThreadImpl thread, NativeTransport transport,
            byte[] challengeContext, String code) throws Exception {
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        ProbeProto.bytes(request, 1, challengeContext);
        ProbeProto.bytes(request, 2, code.getBytes(StandardCharsets.UTF_8));
        ProbeReplies acknowledgment = new ProbeReplies();
        try {
            runOnCore(thread, () -> transport.request(acknowledgment, SERVICE, PROCEED, request.toByteArray()));
            ProbeProto.onlyMessage(acknowledgment.await(), 1);
        } finally {
            runOnCore(thread, acknowledgment::close);
        }
    }

    private static byte[] verifySuccess(byte[] reply, MockLogin5Backend.Account account) throws IOException {
        byte[] success = ProbeProto.onlyMessage(reply, 1);
        byte[] accessToken = ProbeProto.bytes(ProbeProto.bytes(success, 2), 1);
        if (!Arrays.equals(ProbeProto.bytes(success, 1), account.username.getBytes(StandardCharsets.UTF_8))
                || !Arrays.equals(accessToken, account.accessToken.getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalStateException("Orbit returned success with an unexpected fixture identity");
        }
        return success;
    }

    private static byte[] emailRequest(String address) {
        ByteArrayOutputStream email = new ByteArrayOutputStream();
        ProbeProto.bytes(email, 1, address.getBytes(StandardCharsets.UTF_8));

        ByteArrayOutputStream credentials = new ByteArrayOutputStream();
        ProbeProto.bytes(credentials, 13, email.toByteArray());

        ByteArrayOutputStream request = new ByteArrayOutputStream();
        ProbeProto.bytes(request, 1, credentials.toByteArray());
        ProbeProto.bytes(request, 2, "spatch.orbit://login5".getBytes(StandardCharsets.UTF_8));
        ProbeProto.bytes(request, 3, "en-US".getBytes(StandardCharsets.UTF_8));
        ProbeProto.bytes(request, 5, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        return request.toByteArray();
    }

    static void requireEmpty(NativeCredentialsStorage credentials) {
        if (credentials.getStoredCredentials() != null || !credentials.getSavedUsernames().isEmpty()) {
            throw new IllegalStateException("Orbit probe expected empty credential storage");
        }
    }
}
