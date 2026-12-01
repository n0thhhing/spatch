package spatch.orbit;

import android.content.Context;
import android.os.Build;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.connectivity.AnalyticsDelegate;
import com.spotify.connectivity.ApplicationScopeConfiguration;
import com.spotify.connectivity.NativeApplicationScope;
import com.spotify.connectivity.NativeConnectionTypeProvider;
import com.spotify.connectivity.NativeConnectivityPolicyProvider;
import com.spotify.connectivity.Scheduler;
import com.spotify.connectivity.auth.NativeCredentialsStorage;
import com.spotify.connectivity.connectivitysdkcredentialsstorage.PrefsCredentialsStorage;
import com.spotify.connectivity.connectivitysdkpolicyimpl.DefaultConnectionTypeProvider;
import com.spotify.connectivity.connectivitysdkpolicyimpl.DefaultConnectivityPolicyProvider;
import com.spotify.connectivity.connectivitysdkpolicyimpl.NativeConnectivityManager;
import com.spotify.connectivity.trafficsetupimpl.NativeTrafficSetupImpl;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.fileaccess.fileio.NativeFileIO;
import com.spotify.fileaccess.fileioimpl.NativeFileIOImpl;
import com.spotify.jvm.jni.NativeClassLoader;
import com.spotify.prefs.prefsimpl.NativePrefs;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

// Stage A of the authenticated boot: build the connectivity application scope with the captured device id
// and Spotify's own native connectivity defaults. Does NOT yet wire the HTTP factory, setMobileDeviceInfo,
// oauth/login5, or the session — it reports whether the scope object is created, or the native wall it hits.
final class AuthProbe {
    private AuthProbe() {}

    static synchronized String run(Context context, String deviceId) throws Exception {
        NativeClassLoader.setClassLoader(AuthProbe.class.getClassLoader());
        File cache = directory(context.getCacheDir(), "orbit-auth");
        File settings = directory(context.getNoBackupFilesDir(), "orbit-auth");

        NativeTimerManagerThreadImpl thread = NativeTimerManagerThreadImpl.create("Orbit Auth");
        thread.start();
        try {
            NativeRouter router = onCore(thread, NativeRouter::create);
            runOnCore(thread, () -> router.initializeScheduling(new com.spotify.cosmos.cosmosimpl.Scheduler() {
                @Override public boolean isOnSchedulerThread() { return thread.isCurrentThread(); }
                @Override public void post(Runnable callback) { thread.post(callback); }
            }));
            NativePrefs prefs = onCore(thread, NativePrefs::create);
            NativeFileIO files = onCore(thread, NativeFileIOImpl::create);

            Scheduler scheduler = new Scheduler() {
                // Orbit looks this up by name through JNI; connectivity.Scheduler's only method is post(Runnable).
                public void post(Runnable callback) { thread.post(callback); }
            };
            AnalyticsDelegate analytics = new AnalyticsDelegate() {
                // Orbit calls this by name through JNI during connectivity setup; the probe drops events.
                public void logEvent(byte[] name, byte[] payload) {}
            };

            ApplicationScopeConfiguration config = new ApplicationScopeConfiguration();
            config.setCachePath(cache.getPath());
            config.setDeviceId(deviceId);
            config.setDeviceHardwareModel(Build.MODEL);
            config.setDefaultHTTPUserAgent("Spotify/9.2.0.2053 Android/" + Build.VERSION.SDK_INT + " (" + Build.MODEL + ")");

            StubTransport transport = new StubTransport();

            // Pre-calls Spotify makes before building the scope (ail.java): register the HTTP client the core
            // routes requests through, and hand it the device info. Without the factory the core aborts the
            // moment it goes online and instantiates a NativeHttpConnection.
            com.spotify.core.http.NativeHttpConnection.initialize(new OrbitHttp());
            com.spotify.connectivity.MobileDeviceInfo info = new com.spotify.connectivity.MobileDeviceInfo();
            info.setDeviceType(3);
            info.setModel(Build.MODEL);
            info.setBrand(Build.BRAND);
            info.setManufacturer(Build.MANUFACTURER);
            info.setName(Build.MODEL);
            info.setOsVersion(String.valueOf(Build.VERSION.SDK_INT));
            info.setApiLevel(Build.VERSION.SDK_INT);
            info.setCachePath(cache.getPath());
            runOnCore(thread, () -> com.spotify.connectivity.ConnectivitySdk.setMobileDeviceInfo(info));

            // Build the scope OFF the timer thread (on this probe thread). The connectivity subsystem posts to
            // the timer thread and joins it during creation; running the build on the timer thread itself makes
            // that a self-join deadlock. Spotify builds the scope via runBlocking on the cosmos thread with the
            // timer thread free — this mirrors that.
            NativeConnectivityManager mgr = NativeConnectivityManager.create(router, scheduler, analytics, true);
            NativeCredentialsStorage creds = PrefsCredentialsStorage.create(prefs, deviceId);
            NativeConnectionTypeProvider ctp = DefaultConnectionTypeProvider.create(mgr);
            NativeConnectivityPolicyProvider cpp = DefaultConnectivityPolicyProvider.create(mgr);
            NativeTrafficSetupImpl traffic = NativeTrafficSetupImpl.create();
            NativeApplicationScope scope = NativeApplicationScope.create(thread, router, analytics, ctp, cpp, creds, config, transport, traffic, files);
            if (scope == null) return "connectivity application scope: null";

            // Stage B: oauth setup + session, using the captured stored credential (pushed to the app's external
            // files dir as "<username>\n<base64 authBlob>"; never shipped in the APK or committed).
            File credFile = new File(context.getExternalFilesDir(null), "creds.txt");
            if (!credFile.isFile()) {
                return "connectivity application scope created: true (no creds.txt; stopped before session)";
            }
            String[] lines = new String(java.nio.file.Files.readAllBytes(credFile.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim().split("\n");
            String username = lines[0].trim();
            byte[] authBlob = android.util.Base64.decode(lines[1].trim(), android.util.Base64.DEFAULT);
            com.spotify.authentication.credentials.UnencryptedCredentials unenc =
                    new com.spotify.authentication.credentials.UnencryptedCredentials(username, authBlob);

            com.spotify.authentication.login5.Login5Configuration login5Config = new com.spotify.authentication.login5.Login5Configuration();
            login5Config.setClientId(config.getClientId());
            login5Config.setDeviceId(deviceId);

            com.spotify.authentication.login5setupimpl.NativeLogin5SetupImpl login5Setup =
                    com.spotify.authentication.login5setupimpl.NativeLogin5SetupImpl.create(login5Config, thread, scope);
            com.spotify.authentication.oauthsetupimpl.NativeOAuthSetupImpl oauth =
                    com.spotify.authentication.oauthsetupimpl.NativeOAuthSetupImpl.create(
                            login5Config, thread, login5Setup, new com.spotify.authentication.oauth.AccessToken(), unenc, router, scope,
                            new com.spotify.authentication.oauthsetupimpl.Login5BackoffConfig(), false, false);
            // The session-create native (0xb82180) returns null when this Map is empty: it builds a std::map
            // from the entries and aborts the session config when size()==0. The Map is the account's Product
            // State (AccountAttribute) map; its values are strings ("1"/"0" for booleans). The real map is the
            // SpatchBoot "ProductStateMap" capture saved as product-state.txt ("key = value" lines) beside
            // creds.txt; without it a minimal premium map is enough to create the session.
            java.util.Map<String, String> productState = new java.util.HashMap<>();
            File stateFile = new File(context.getExternalFilesDir(null), "product-state.txt");
            if (stateFile.isFile()) {
                for (String line : java.nio.file.Files.readAllLines(stateFile.toPath())) {
                    int eq = line.indexOf(" = ");
                    if (eq > 0) productState.put(line.substring(0, eq).trim(), line.substring(eq + 3));
                }
            }
            if (productState.isEmpty()) {
                productState.put("type", "premium");
                productState.put("catalogue", "premium");
                productState.put("filter-explicit-content", "0");
            }
            com.spotify.connectivity.auth.NativeSession session =
                    com.spotify.connectivity.auth.NativeSession.createNativeSessionWithoutAp(
                            thread, scope, unenc, oauth, productState, deviceId);

            if (session == null) return "scope created, session NULL";
            String canonical = onCore(thread, session::getCanonicalUsername);

            // Stage D (p/y74.java cases 10/11): pubsub over a websocket transport, then the authenticated scope.
            // The websocket transport never connects yet, so the dealer stays offline; the scope should still build.
            android.util.Log.i("SpatchOrbit", "session ok (" + canonical + "); creating pubsub");
            com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl pubsub =
                    com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl.create(new StubTransport(), thread, oauth, scope);
            com.spotify.connectivity.AuthenticatedScopeConfiguration authConfig = new com.spotify.connectivity.AuthenticatedScopeConfiguration();
            authConfig.setCachePath(cache.getPath());
            authConfig.setClientId(config.getClientId());
            authConfig.setClientVersionLong("9.2.0.2053");
            authConfig.setDeviceId(deviceId);
            authConfig.setWebgateLocale(java.util.Locale.getDefault().toLanguageTag());
            authConfig.setWebgateTimeZone(java.util.TimeZone.getDefault().getID());
            authConfig.setWebgateUserAgentParameterAppPlatform("Android");
            authConfig.setWebgateUserAgentParameterAppVersion("9.2.0.2053");
            authConfig.setWebgateUserAgentParameterOsVersion(String.valueOf(Build.VERSION.SDK_INT));
            authConfig.setWebgateUserAgentParameterExtraInformation(Build.MODEL);
            android.util.Log.i("SpatchOrbit", "pubsub " + (pubsub != null) + "; creating authenticated scope");
            com.spotify.connectivity.NativeAuthenticatedScope authScope = onCore(thread, () -> com.spotify.connectivity.NativeAuthenticatedScope.create(
                    thread, router, scope, session, pubsub, analytics, authConfig, files));
            if (authScope == null) return "session created (" + canonical + "), authenticated scope NULL";

            return "AUTH SCOPE CREATED. getCanonicalUsername=" + canonical + " (creds user=" + username + ", product state "
                    + productState.size() + " keys" + (stateFile.isFile() ? " from file" : " stub") + ")";
        } finally {
            // stop()/destroy() must run on a thread OTHER than the timer thread; posting stop() to the timer
            // thread makes it join itself (Resource deadlock). The probe thread we are on is the right caller.
            try { thread.stop(); } catch (Throwable ignored) {}
            thread.destroy();
        }
    }

    private static <T> T onCore(NativeTimerManagerThreadImpl thread, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        thread.post(task);
        return task.get();
    }

    private static void runOnCore(NativeTimerManagerThreadImpl thread, Runnable action) throws Exception {
        onCore(thread, () -> { action.run(); return null; });
    }

    private static File directory(File parent, String name) throws IOException {
        File directory = new File(parent, name);
        if (!directory.mkdirs() && !directory.isDirectory()) throw new IOException("Could not create " + directory);
        return directory;
    }
}
