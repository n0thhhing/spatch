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

            return "connectivity application scope created: " + (scope != null)
                    + "\ndeviceId=" + deviceId + " enableClientToken=" + config.getEnableClientToken();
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
