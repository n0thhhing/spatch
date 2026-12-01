package spatch.orbit;

import static spatch.orbit.OrbitBoot.onCore;
import static spatch.orbit.OrbitBoot.runOnCore;

import android.content.Context;
import android.os.Build;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.connectivity.AnalyticsDelegate;
import com.spotify.connectivity.ApplicationScopeConfiguration;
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
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperanto.Transport;
import com.spotify.esperanto.esperantoimpl.NativeTransport;
import com.spotify.fileaccess.fileio.NativeFileIO;
import com.spotify.prefs.prefsimpl.NativePrefs;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

final class Login5Probe {
    private static final String SERVICE = "spotify.authentication.login5.impl.proto.Login5";
    private static final String METHOD = "authenticate";
    // AuthenticateResult.failure is field 2 and its enum reason is field 1.
    private static final byte[] HTTP_TRANSPORT_ERROR = {0x12, 2, 0x08, 4};

    private Login5Probe() {}

    static String run(Context context, String cachePath, NativeTimerManagerThreadImpl thread, NativeRouter router,
            NativePrefs prefs, NativeFileIO files) throws Exception {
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
            runOnCore(thread, () -> {
                connectivity.setConnectionType(ConnectionType.NONE, false);
                connectivity.setNetworkAllowed(false);
                if (connectivity.isNetworkAllowed()) {
                    throw new IllegalStateException("Pre-login probe requires offline connectivity");
                }
            });
            NativeTrafficSetupImpl traffic = onCore(thread, NativeTrafficSetupImpl::create);
            try {
                NativeCredentialsStorage credentials = onCore(thread, () -> PrefsCredentialsStorage.create(prefs, deviceId));
                try {
                    return probeScope(thread, router, files, analytics, config, traffic, credentials, connectivity);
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

    private static String probeScope(NativeTimerManagerThreadImpl thread, NativeRouter router, NativeFileIO files,
            AnalyticsDelegate analytics, ApplicationScopeConfiguration config, NativeTrafficSetupImpl traffic,
            NativeCredentialsStorage credentials, NativeConnectivityManager connectivity) throws Exception {
        NativeConnectionTypeProvider connectionType = onCore(thread, () -> DefaultConnectionTypeProvider.create(connectivity));
        try {
            NativeConnectivityPolicyProvider policy = onCore(thread, () -> DefaultConnectivityPolicyProvider.create(connectivity));
            try {
                NativeApplicationScope scope = onCore(thread, () -> NativeApplicationScope.create(thread, router, analytics,
                        connectionType, policy, credentials, config, null, traffic, files));
                try {
                    return probeAuthenticate(thread, scope, credentials);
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

    private static String probeAuthenticate(NativeTimerManagerThreadImpl thread, NativeApplicationScope scope,
            NativeCredentialsStorage credentials) throws Exception {
        FirstReply first = new FirstReply();
        byte[] reply;
        try {
            runOnCore(thread, () -> {
                requireEmpty(credentials);
                Transport transport = scope.getNativeLogin5Transport();
                if (!(transport instanceof NativeTransport)) {
                    throw new IllegalStateException("Orbit did not provide a native Login5 transport");
                }
                ((NativeTransport) transport).subscribe(first, SERVICE, METHOD, emailRequest());
            });
            reply = first.await();
        } finally {
            runOnCore(thread, first::close);
        }
        runOnCore(thread, () -> requireEmpty(credentials));
        if (!Arrays.equals(reply, HTTP_TRANSPORT_ERROR)) {
            throw new IllegalStateException("Login5 did not return httpTransportError for the offline email request");
        }
        return "Login5 authenticate returned httpTransportError (4). Credential storage is empty.";
    }

    private static byte[] emailRequest() {
        ByteArrayOutputStream email = new ByteArrayOutputStream();
        writeField(email, 1, "orbit-probe@example.invalid".getBytes(StandardCharsets.UTF_8));

        ByteArrayOutputStream credentials = new ByteArrayOutputStream();
        writeField(credentials, 13, email.toByteArray());

        ByteArrayOutputStream request = new ByteArrayOutputStream();
        writeField(request, 1, credentials.toByteArray());
        writeField(request, 2, "spatch.orbit://login5".getBytes(StandardCharsets.UTF_8));
        writeField(request, 3, "en-US".getBytes(StandardCharsets.UTF_8));
        writeField(request, 5, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        return request.toByteArray();
    }

    private static void writeField(ByteArrayOutputStream output, int number, byte[] value) {
        output.write((number << 3) | 2);
        int length = value.length;
        while (length >= 0x80) {
            output.write((length & 0x7f) | 0x80);
            length >>>= 7;
        }
        output.write(length);
        output.write(value, 0, value.length);
    }

    private static void requireEmpty(NativeCredentialsStorage credentials) {
        if (credentials.getStoredCredentials() != null || !credentials.getSavedUsernames().isEmpty()) {
            throw new IllegalStateException("Pre-login probe expected empty credential storage");
        }
    }
}
