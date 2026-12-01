package spatch.orbit;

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
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class Login5Probe {
    private Login5Probe() {}

    static String run(Context context, String cachePath, NativeTimerManagerThreadImpl thread, NativeRouter router,
            NativePrefs prefs, NativeFileIO files) {
        String packageName = context.getPackageName();
        String clientId = UUID.nameUUIDFromBytes(packageName.getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
        String deviceId = UUID.randomUUID().toString().replace("-", "");
        ApplicationScopeConfiguration config = new ApplicationScopeConfiguration(
                clientId, deviceId, cachePath, Build.MODEL, packageName);
        ConnectivitySdk.setMobileDeviceInfo(new MobileDeviceInfo(context.getResources(), cachePath, packageName));
        AnalyticsDelegate analytics = (name, bytes) -> {
            // The probe has no event transport.
        };

        NativeConnectivityManager connectivity = NativeConnectivityManager.create(router, thread::post, analytics, false);
        try {
            connectivity.setConnectionType(ConnectionType.NONE, false);
            connectivity.setNetworkAllowed(false);
            if (connectivity.isNetworkAllowed()) {
                throw new IllegalStateException("Pre-login probe requires offline connectivity");
            }
            NativeTrafficSetupImpl traffic = NativeTrafficSetupImpl.create();
            try {
                NativeCredentialsStorage credentials = PrefsCredentialsStorage.create(prefs, deviceId);
                try {
                    return probeScope(thread, router, files, analytics, config, traffic, credentials, connectivity);
                } finally {
                    credentials.destroy();
                }
            } finally {
                traffic.destroy();
            }
        } finally {
            connectivity.destroy();
        }
    }

    private static String probeScope(NativeTimerManagerThreadImpl thread, NativeRouter router, NativeFileIO files,
            AnalyticsDelegate analytics, ApplicationScopeConfiguration config, NativeTrafficSetupImpl traffic,
            NativeCredentialsStorage credentials, NativeConnectivityManager connectivity) {
        NativeConnectionTypeProvider connectionType = DefaultConnectionTypeProvider.create(connectivity);
        try {
            NativeConnectivityPolicyProvider policy = DefaultConnectivityPolicyProvider.create(connectivity);
            try {
                NativeApplicationScope scope = NativeApplicationScope.create(thread, router, analytics,
                        connectionType, policy, credentials, config, null, traffic, files);
                try {
                    Transport transport = scope.getNativeLogin5Transport();
                    if (!(transport instanceof NativeTransport) || !((NativeTransport) transport).isOpen()) {
                        throw new IllegalStateException("Orbit did not create a Login5 transport");
                    }
                    if (credentials.getStoredCredentials() != null || !credentials.getSavedUsernames().isEmpty()) {
                        throw new IllegalStateException("Pre-login probe expected empty credential storage");
                    }
                    return "Login5 native transport ready with empty credential storage";
                } finally {
                    try {
                        scope.prepareForShutdown();
                    } finally {
                        scope.destroy();
                    }
                }
            } finally {
                policy.destroy();
            }
        } finally {
            connectionType.destroy();
        }
    }
}
