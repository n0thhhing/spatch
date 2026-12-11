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
    private static final String TAG = "SpatchOrbit";
    private static final long FULL_SCOPE_SHUTDOWN_TIMEOUT_MS = 4000L;

    static final class LiveCore {
        final String deviceId;
        final String canonicalUsername;
        final RouterTransport transport;
        final String summary;

        private final NativeTimerManagerThreadImpl thread;
        private final NativeRouter router;
        private final NativePrefs prefs;
        private final NativeFileIO files;
        private final NativeConnectivityManager mgr;
        private final com.spotify.settings.settingsimpl.NativeSettings nativeSettings;
        private final HostNetwork network;
        private final NativeCredentialsStorage creds;
        private final NativeConnectionTypeProvider ctp;
        private final NativeConnectivityPolicyProvider cpp;
        private final NativeTrafficSetupImpl traffic;
        private final NativeApplicationScope scope;
        private final com.spotify.authentication.login5setupimpl.NativeLogin5SetupImpl login5Setup;
        private final com.spotify.authentication.oauthsetupimpl.NativeOAuthSetupImpl oauth;
        private final com.spotify.connectivity.auth.NativeSession session;
        private final HostWebSocket pubsubWs;
        private final HostWebSocket dealerWs1;
        private final HostWebSocket dealerWs2;
        private final com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl pubsub;
        private final com.spotify.connectivity.NativeAuthenticatedScope authScope;
        private final com.spotify.core.coreimpl.NativeApplicationScopeImpl coreScope;
        private final com.spotify.remoteconfig.NativeRemoteConfigImpl remoteConfig;
        private final com.spotify.appstorage.userdirectoryimpl.NativeUserDirectoryManagerImpl userDirectory;
        private final com.spotify.localfiles.localfilesimpl.NativeLocalFilesDelegate localFiles;
        @SuppressWarnings("unused") private final com.spotify.offline.NativeOfflinePluginRegistry plugins;
        private final com.spotify.offline.NativeForegroundProvider foreground;
        private final io.reactivex.rxjava3.subjects.BehaviorSubject<Boolean> foregroundSubject;
        @SuppressWarnings("unused") private final com.spotify.native_crypto.NativeCryptoProvider crypto;
        private final com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl fullScope;
        private volatile boolean shutDown;

        LiveCore(
                String deviceId,
                String canonicalUsername,
                RouterTransport transport,
                String summary,
                NativeTimerManagerThreadImpl thread,
                NativeRouter router,
                NativePrefs prefs,
                NativeFileIO files,
                NativeConnectivityManager mgr,
                com.spotify.settings.settingsimpl.NativeSettings nativeSettings,
                HostNetwork network,
                NativeCredentialsStorage creds,
                NativeConnectionTypeProvider ctp,
                NativeConnectivityPolicyProvider cpp,
                NativeTrafficSetupImpl traffic,
                NativeApplicationScope scope,
                com.spotify.authentication.login5setupimpl.NativeLogin5SetupImpl login5Setup,
                com.spotify.authentication.oauthsetupimpl.NativeOAuthSetupImpl oauth,
                com.spotify.connectivity.auth.NativeSession session,
                HostWebSocket pubsubWs,
                HostWebSocket dealerWs1,
                HostWebSocket dealerWs2,
                com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl pubsub,
                com.spotify.connectivity.NativeAuthenticatedScope authScope,
                com.spotify.core.coreimpl.NativeApplicationScopeImpl coreScope,
                com.spotify.remoteconfig.NativeRemoteConfigImpl remoteConfig,
                com.spotify.appstorage.userdirectoryimpl.NativeUserDirectoryManagerImpl userDirectory,
                com.spotify.localfiles.localfilesimpl.NativeLocalFilesDelegate localFiles,
                com.spotify.offline.NativeOfflinePluginRegistry plugins,
                com.spotify.offline.NativeForegroundProvider foreground,
                io.reactivex.rxjava3.subjects.BehaviorSubject<Boolean> foregroundSubject,
                com.spotify.native_crypto.NativeCryptoProvider crypto,
                com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl fullScope) {
            this.deviceId = deviceId;
            this.canonicalUsername = canonicalUsername;
            this.transport = transport;
            this.summary = summary;
            this.thread = thread;
            this.router = router;
            this.prefs = prefs;
            this.files = files;
            this.mgr = mgr;
            this.nativeSettings = nativeSettings;
            this.network = network;
            this.creds = creds;
            this.ctp = ctp;
            this.cpp = cpp;
            this.traffic = traffic;
            this.scope = scope;
            this.login5Setup = login5Setup;
            this.oauth = oauth;
            this.session = session;
            this.pubsubWs = pubsubWs;
            this.dealerWs1 = dealerWs1;
            this.dealerWs2 = dealerWs2;
            this.pubsub = pubsub;
            this.authScope = authScope;
            this.coreScope = coreScope;
            this.remoteConfig = remoteConfig;
            this.userDirectory = userDirectory;
            this.localFiles = localFiles;
            this.plugins = plugins;
            this.foreground = foreground;
            this.foregroundSubject = foregroundSubject;
            this.crypto = crypto;
            this.fullScope = fullScope;
        }

        void setForeground(boolean active) {
            if (!shutDown) foregroundSubject.onNext(active);
        }

        // Tears down Orbit scopes in Spotify's reverse Nucleus dependency order; must run off the core timer thread.
        synchronized void shutdown() {
            if (shutDown) return;
            shutDown = true;
            if (thread.isCurrentThread()) {
                throw new IllegalStateException("LiveCore.shutdown() must run off the core timer thread");
            }
            android.util.Log.i(TAG, "Orbit core teardown starting");

            // Phase 0: quiesce Java/Rust callers before tearing down native scopes.
            safeRun("CoreBridge.uninstall", spatch.CoreBridge::uninstall);
            safeRun("RouterTransport.close", transport::close);
            safeRun("foregroundSubject.onComplete", foregroundSubject::onComplete);
            safeRun("NativeForegroundProvider.stop", foreground::stop);

            // Phase 1: inner authenticated full scope.
            boolean coreAlive = runOnCoreBounded("fullScope teardown", FULL_SCOPE_SHUTDOWN_TIMEOUT_MS, () -> {
                nativeSettings.exitAuthenticatedScope();
                fullScope.prepareForShutdown();
                fullScope.flushCaches();
                fullScope.destroy();
            });
            if (!coreAlive) {
                android.util.Log.w(TAG, "fullScope teardown timed out; killing core thread");
                safeRun("thread.kill", () -> thread.kill(6));
                return;
            }
            safeOnCore("localFiles/remoteConfig destroy", () -> {
                localFiles.destroy();
                remoteConfig.destroy();
            });
            safeOnCore("authScope.destroy", authScope::destroy);
            safeRun("HostWebSocket.close", () -> {
                pubsubWs.close();
                dealerWs1.close();
                dealerWs2.close();
            });
            safeOnCore("pubsub.destroy", pubsub::destroy);
            safeOnCore("userDirectory.destroy", userDirectory::destroy);

            // blockingLogout posts to the core thread and waits, so it must run off the core thread.
            safeRun("session.blockingLogout", session::blockingLogout);
            safeOnCore("session shutdown", () -> {
                session.prepareForShutdown();
                session.destroy();
            });

            // Phase 2: middle OAuth scope.
            safeOnCore("oauth.destroy", oauth::destroy);

            // Phase 3: outer background scope.
            safeOnCore("nativeSettings.destroy", nativeSettings::destroy);
            safeOnCore("coreScope shutdown", () -> {
                coreScope.prepareForShutdown();
                coreScope.destroy();
            });
            safeRun("HostNetwork.close", network::close);
            safeOnCore("connectivity shutdown", () -> {
                scope.prepareForShutdown();
                login5Setup.destroy();
                scope.destroy();
                cpp.destroy();
                ctp.destroy();
                creds.destroy();
                mgr.destroy();
            });
            safeOnCore("files.destroy", files::destroy);
            safeOnCore("router shutdown", () -> {
                router.deinitializeScheduling();
                router.destroy();
            });
            safeOnCore("traffic.destroy", traffic::destroy);
            safeOnCore("prefs.destroy", prefs::destroy);

            // Phase 4: stop and destroy the core timer thread off the core thread to avoid self-join deadlock.
            safeRun("thread.stop", thread::stop);
            safeRun("thread.destroy", thread::destroy);
            android.util.Log.i(TAG, "Orbit core teardown complete");
        }

        private boolean runOnCoreBounded(String label, long timeoutMs, Runnable action) {
            FutureTask<Void> task = new FutureTask<>(() -> {
                action.run();
                return null;
            });
            thread.post(task);
            try {
                task.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
                return true;
            } catch (java.util.concurrent.TimeoutException timeout) {
                android.util.Log.w(TAG, "teardown step timed out: " + label);
                return false;
            } catch (Throwable error) {
                android.util.Log.w(TAG, "teardown step failed: " + label, error);
                return true;
            }
        }

        private void safeOnCore(String label, Runnable action) {
            try {
                runOnCore(thread, action);
            } catch (Throwable error) {
                android.util.Log.w(TAG, "teardown step failed: " + label, error);
            }
        }

        private static void safeRun(String label, Runnable action) {
            try {
                action.run();
            } catch (Throwable error) {
                android.util.Log.w(TAG, "teardown step failed: " + label, error);
            }
        }
    }

    static final class BootResult {
        final LiveCore core;
        final String message;

        BootResult(LiveCore core, String message) {
            this.core = core;
            this.message = message;
        }
    }

    private static LiveCore liveCore;

    private AuthProbe() {}

    static synchronized LiveCore currentCore() {
        return liveCore;
    }

    static synchronized void shutdown() {
        LiveCore core = liveCore;
        liveCore = null;
        if (core != null) {
            core.shutdown();
        }
    }

    static synchronized BootResult boot(Context context, String deviceId) throws Exception {
        if (liveCore != null) {
            return new BootResult(liveCore, liveCore.summary);
        }
        NativeClassLoader.setClassLoader(AuthProbe.class.getClassLoader());
        // Store Orbit's cache under no-backup app files so Android does not evict offline downloads under storage pressure.
        File cache = directory(context.getNoBackupFilesDir(), "orbit-auth-cache");
        File settings = directory(context.getNoBackupFilesDir(), "orbit-auth");

        NativeTimerManagerThreadImpl thread = NativeTimerManagerThreadImpl.create("Orbit Auth");
        boolean keepCoreAlive = false;
        HostNetwork network = null;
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
            // Spotify creates Settings in its background scope from these same objects (p/td71.java) and hands it the
            // full scope later; it owns the audio quality, gapless and offline settings and serves the Settings service.
            com.spotify.settings.settingsimpl.NativeSettings nativeSettings = onCore(thread, () ->
                    com.spotify.settings.settingsimpl.NativeSettings.create(thread, router, prefs, mgr, settings.getPath()));
            runOnCore(thread, () -> nativeSettings.setDelegate(new com.spotify.settings.settings.SettingsDelegate() {
                // Spotify only posts a notification when the private-session timer ends; the host has none to show.
                public void onIncognitoModeDisabledByTimer() {}
            }));
            network = HostNetwork.watch(context, thread, mgr);
            NativeCredentialsStorage creds = PrefsCredentialsStorage.create(prefs, deviceId);
            NativeConnectionTypeProvider ctp = DefaultConnectionTypeProvider.create(mgr);
            NativeConnectivityPolicyProvider cpp = DefaultConnectivityPolicyProvider.create(mgr);
            NativeTrafficSetupImpl traffic = NativeTrafficSetupImpl.create();
            NativeApplicationScope scope = NativeApplicationScope.create(thread, router, analytics, ctp, cpp, creds, config, transport, traffic, files);
            if (scope == null) return new BootResult(null, "connectivity application scope: null");

            // Stage B: oauth setup + session, using the captured stored credential (pushed to the app's external
            // files dir as "<username>\n<base64 authBlob>"; never shipped in the APK or committed).
            File credFile = new File(context.getExternalFilesDir(null), "creds.txt");
            if (!credFile.isFile()) {
                return new BootResult(null, "connectivity application scope created: true (no creds.txt; stopped before session)");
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

            if (session == null) return new BootResult(null, "scope created, session NULL");
            String canonical = onCore(thread, session::getCanonicalUsername);

            // Stage D (p/y74.java cases 10/11): pubsub over a websocket transport, then the authenticated scope.
            android.util.Log.i(TAG, "session ok (" + canonical + "); creating pubsub");
            HostWebSocket pubsubWs = new HostWebSocket(thread);
            com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl pubsub =
                    com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl.create(pubsubWs, thread, oauth, scope);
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
            android.util.Log.i(TAG, "pubsub " + (pubsub != null) + "; creating authenticated scope");
            com.spotify.connectivity.NativeAuthenticatedScope authScope = onCore(thread, () -> com.spotify.connectivity.NativeAuthenticatedScope.create(
                    thread, router, scope, session, pubsub, analytics, authConfig, files));
            if (authScope == null) return new BootResult(null, "session created (" + canonical + "), authenticated scope NULL");

            // Stage E (p/kan.java b()): the full authenticated scope, the one that hosts the player.
            android.util.Log.i(TAG, "authenticated scope ok; creating full scope");
            com.spotify.core.coreimpl.NativeApplicationScopeImpl coreScope = onCore(thread, () ->
                    com.spotify.core.coreimpl.NativeApplicationScopeImpl.create(thread, router, prefs,
                            new com.spotify.core.coreimpl.ApplicationScopeConfiguration(cache.getPath(), settings.getPath()),
                            new DroppedEvents(), files));
            // Remote config: last start's fetched values; a fresh fetch below is saved for the next start.
            File remoteConfigFile = new File(settings, "remote-config.pb");
            com.spotify.remoteconfig.NativeRemoteConfigImpl remoteConfig = onCore(thread, () ->
                    com.spotify.remoteconfig.NativeRemoteConfigImpl.createInternal(HostRemoteConfig.load(remoteConfigFile)));
            com.spotify.appstorage.userdirectoryimpl.NativeUserDirectoryManagerImpl userDirectory = onCore(thread, () ->
                    com.spotify.appstorage.userdirectoryimpl.NativeUserDirectoryManagerImpl.create(canonical, cache.getPath(), settings.getPath()));

            com.spotify.core.corefullimpl.FullAuthenticatedScopeConfiguration fullConfig = new com.spotify.core.corefullimpl.FullAuthenticatedScopeConfiguration();
            fullConfig.setBrand(Build.BRAND);
            fullConfig.setCachePath(cache.getPath());
            fullConfig.setCanPlay(true);
            fullConfig.setClientId(config.getClientId());
            fullConfig.setConnectDiscoveryEnabled(true);
            fullConfig.setDescription("android");
            fullConfig.setDescriptionShort("android");
            fullConfig.setDeviceId(deviceId);
            fullConfig.setDeviceModelName("Android");
            fullConfig.setDeviceName("Spatch " + Build.MODEL);
            fullConfig.setDeviceType(3);
            fullConfig.setEnableRemoteSleepTimer(true);
            fullConfig.setLocale(java.util.Locale.getDefault().toLanguageTag());
            fullConfig.setModel(Build.MODEL);
            fullConfig.setNativeBundleId("full");
            fullConfig.setSettingsPath(settings.getPath());
            fullConfig.setVersionName("9.2.0.2053");
            fullConfig.setVersionNumber(920002053);
            fullConfig.setVolumeSteps(32);

            com.spotify.localfiles.localfilesimpl.NativeLocalFilesDelegate localFiles =
                    com.spotify.localfiles.localfilesimpl.NativeLocalFilesDelegate.noop();
            com.spotify.offline.NativeOfflinePluginRegistry plugins = new com.spotify.offline.NativeOfflinePluginRegistry(java.util.Collections.emptyList());
            io.reactivex.rxjava3.subjects.BehaviorSubject<Boolean> foregroundSubject =
                    io.reactivex.rxjava3.subjects.BehaviorSubject.createDefault(true);
            com.spotify.offline.NativeForegroundProvider foreground = new com.spotify.offline.NativeForegroundProvider(foregroundSubject);
            // DeviceLocationResponse{status: PERMISSION_UNAVAILABLE}; the host never shares location.
            com.spotify.esperanto.esperanto.Transport location = new SingleOnlyTransport(new byte[]{0x08, 0x02});
            HostWebSocket dealerWs1 = new HostWebSocket(thread);
            HostWebSocket dealerWs2 = new HostWebSocket(thread);
            com.spotify.native_crypto.NativeCryptoProvider crypto = com.spotify.native_crypto.NativeCryptoProvider.createIfSupported();
            com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl fullScope = onCore(thread, () ->
                    com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl.create(thread, router, prefs, remoteConfig, mgr,
                            scope, session, authScope, coreScope, localFiles, userDirectory, fullConfig, plugins, foreground, files,
                            null, location, dealerWs1, dealerWs2, crypto));
            if (fullScope == null) return new BootResult(null, "authenticated scope created (" + canonical + "), full scope NULL");
            runOnCore(thread, () -> nativeSettings.enterAuthenticatedScope(fullScope, session));
            HostRemoteConfig.refresh(remoteConfigFile);

            RouterTransport routerTransport = new RouterTransport(thread, router);
            spatch.CoreBridge.install(routerTransport);
            spatch.CoreBridge.installWebgate(new HostWebgate());
            keepCoreAlive = true;

            String summary = "FULL SCOPE CREATED. getCanonicalUsername=" + canonical
                    + " (crypto " + (crypto != null) + ", product state " + productState.size() + " keys)";
            liveCore = new LiveCore(deviceId, canonical, routerTransport, summary,
                    thread, router, prefs, files, mgr, nativeSettings, network, creds, ctp, cpp, traffic, scope,
                    login5Setup, oauth, session, pubsubWs, dealerWs1, dealerWs2, pubsub, authScope, coreScope,
                    remoteConfig, userDirectory, localFiles, plugins, foreground, foregroundSubject, crypto, fullScope);
            return new BootResult(liveCore, summary);

        } finally {
            // stop()/destroy() must run on a thread OTHER than the timer thread; posting stop() to the timer
            // thread makes it join itself (Resource deadlock). The probe thread we are on is the right caller.
            if (!keepCoreAlive) {
                if (network != null) network.close();
                try { thread.stop(); } catch (Throwable ignored) {}
                thread.destroy();
            }
        }
    }

    // The core sends analytics events through this; the host drops them and reports success.
    private static final class DroppedEvents implements com.spotify.eventsender.api.EventSenderCoreBridge {
        @Override public void queueMetricsDataSnapshotForSending(byte[] eventName, byte[] payload) {}

        @Override public int send(byte[] eventName, byte[] payload, byte[] username, com.spotify.eventsender.api.EventPersistedCallback callback) {
            return 0;
        }
    }

    // Answers every callSingle with a fixed reply.
    private static final class SingleOnlyTransport implements com.spotify.esperanto.esperanto.Transport {
        private final byte[] reply;
        SingleOnlyTransport(byte[] reply) { this.reply = reply; }
        public io.reactivex.rxjava3.core.Single<byte[]> callSingle(String service, String method, byte[] payload) { return io.reactivex.rxjava3.core.Single.just(reply); }
        public io.reactivex.rxjava3.core.Observable<byte[]> callStream(String service, String method, byte[] payload) { return io.reactivex.rxjava3.core.Observable.never(); }
        public byte[] callSync(String service, String method, byte[] payload) { return new byte[0]; }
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
