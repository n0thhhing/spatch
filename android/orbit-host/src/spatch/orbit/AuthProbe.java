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
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

// Boots Orbit in two stages: Stage A brings up the background/connectivity/prefs/login5 scope and checks
// HostAuthStorage for a stored user; Stage B-E brings up the authenticated full scope and player.
final class AuthProbe {
    private static final String TAG = "SpatchOrbit";
    private static final long FULL_SCOPE_SHUTDOWN_TIMEOUT_MS = 4000L;

    static final class BackgroundScope {
        final String deviceId;
        final String clientId;
        final File cache;
        final File settings;
        final File productStateFile;
        final File sessionFile;
        final NativeTimerManagerThreadImpl thread;
        final NativeRouter router;
        final NativePrefs prefs;
        final NativeFileIO files;
        final NativeConnectivityManager mgr;
        final com.spotify.settings.settingsimpl.NativeSettings nativeSettings;
        final HostNetwork network;
        final NativeCredentialsStorage creds;
        final NativeConnectionTypeProvider ctp;
        final NativeConnectivityPolicyProvider cpp;
        final NativeTrafficSetupImpl traffic;
        final NativeApplicationScope scope;
        final com.spotify.core.coreimpl.NativeApplicationScopeImpl coreScope;
        final com.spotify.authentication.login5setupimpl.NativeLogin5SetupImpl login5Setup;
        final AnalyticsDelegate analytics;
        private volatile boolean shutDown;

        BackgroundScope(
                String deviceId,
                String clientId,
                File cache,
                File settings,
                File productStateFile,
                File sessionFile,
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
                com.spotify.core.coreimpl.NativeApplicationScopeImpl coreScope,
                com.spotify.authentication.login5setupimpl.NativeLogin5SetupImpl login5Setup,
                AnalyticsDelegate analytics) {
            this.deviceId = deviceId;
            this.clientId = clientId;
            this.cache = cache;
            this.settings = settings;
            this.productStateFile = productStateFile;
            this.sessionFile = sessionFile;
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
            this.coreScope = coreScope;
            this.login5Setup = login5Setup;
            this.analytics = analytics;
        }

        synchronized void shutdown() {
            if (shutDown) return;
            shutDown = true;
            if (thread.isCurrentThread()) {
                throw new IllegalStateException("BackgroundScope.shutdown() must run off the core timer thread");
            }
            safeOnCore(thread, "nativeSettings.destroy", nativeSettings::destroy);
            safeOnCore(thread, "coreScope shutdown", () -> {
                coreScope.prepareForShutdown();
                coreScope.destroy();
            });
            safeRun("HostNetwork.close", network::close);
            safeOnCore(thread, "connectivity shutdown", () -> {
                scope.prepareForShutdown();
                login5Setup.destroy();
                scope.destroy();
                cpp.destroy();
                ctp.destroy();
                creds.destroy();
                mgr.destroy();
            });
            safeOnCore(thread, "files.destroy", files::destroy);
            safeOnCore(thread, "router shutdown", () -> {
                router.deinitializeScheduling();
                router.destroy();
            });
            safeOnCore(thread, "traffic.destroy", traffic::destroy);
            safeOnCore(thread, "prefs.destroy", prefs::destroy);
            safeRun("thread.stop", thread::stop);
            safeRun("thread.destroy", thread::destroy);
        }
    }

    static final class PendingLogin {
        final BackgroundScope bg;
        final HostLogin5 login5;

        PendingLogin(BackgroundScope bg) {
            this.bg = bg;
            this.login5 = new HostLogin5(bg.thread, bg.login5Setup.getNativeTransport());
        }

        void shutdown() {
            login5.cancel();
            bg.shutdown();
        }
    }

    static final class LiveCore {
        final String deviceId;
        final String canonicalUsername;
        final RouterTransport transport;
        final String summary;

        private final BackgroundScope bg;
        private final com.spotify.authentication.oauthsetupimpl.NativeOAuthSetupImpl oauth;
        private final com.spotify.connectivity.auth.NativeSession session;
        private final HostWebSocket pubsubWs;
        private final HostWebSocket dealerWs1;
        private final HostWebSocket dealerWs2;
        private final com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl pubsub;
        private final com.spotify.connectivity.NativeAuthenticatedScope authScope;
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
                BackgroundScope bg,
                String canonicalUsername,
                RouterTransport transport,
                String summary,
                com.spotify.authentication.oauthsetupimpl.NativeOAuthSetupImpl oauth,
                com.spotify.connectivity.auth.NativeSession session,
                HostWebSocket pubsubWs,
                HostWebSocket dealerWs1,
                HostWebSocket dealerWs2,
                com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl pubsub,
                com.spotify.connectivity.NativeAuthenticatedScope authScope,
                com.spotify.remoteconfig.NativeRemoteConfigImpl remoteConfig,
                com.spotify.appstorage.userdirectoryimpl.NativeUserDirectoryManagerImpl userDirectory,
                com.spotify.localfiles.localfilesimpl.NativeLocalFilesDelegate localFiles,
                com.spotify.offline.NativeOfflinePluginRegistry plugins,
                com.spotify.offline.NativeForegroundProvider foreground,
                io.reactivex.rxjava3.subjects.BehaviorSubject<Boolean> foregroundSubject,
                com.spotify.native_crypto.NativeCryptoProvider crypto,
                com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl fullScope) {
            this.bg = bg;
            this.deviceId = bg.deviceId;
            this.canonicalUsername = canonicalUsername;
            this.transport = transport;
            this.summary = summary;
            this.oauth = oauth;
            this.session = session;
            this.pubsubWs = pubsubWs;
            this.dealerWs1 = dealerWs1;
            this.dealerWs2 = dealerWs2;
            this.pubsub = pubsub;
            this.authScope = authScope;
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

        synchronized void shutdown(boolean removeStoredUser) {
            if (shutDown) return;
            shutDown = true;
            if (bg.thread.isCurrentThread()) {
                throw new IllegalStateException("LiveCore.shutdown() must run off the core timer thread");
            }
            android.util.Log.i(TAG, "Orbit core teardown starting");

            // Phase 0: quiesce Java/Rust callers before tearing down native scopes.
            safeRun("CoreBridge.uninstall", spatch.CoreBridge::uninstall);
            safeRun("RouterTransport.close", transport::close);
            safeRun("foregroundSubject.onComplete", foregroundSubject::onComplete);
            safeRun("NativeForegroundProvider.stop", foreground::stop);

            if (removeStoredUser) {
                safeRun("HostAuthStorage.removeUser", () -> {
                    try {
                        HostAuthStorage.removeUser(bg.thread, bg.scope.getNativeAuthStorageTransport(), bg.sessionFile);
                    } catch (Throwable error) {
                        android.util.Log.w(TAG, "removeUser failed", error);
                    }
                });
                bg.productStateFile.delete();
            }

            // Phase 1: inner authenticated full scope.
            boolean coreAlive = runOnCoreBounded(bg.thread, "fullScope teardown", FULL_SCOPE_SHUTDOWN_TIMEOUT_MS, () -> {
                bg.nativeSettings.exitAuthenticatedScope();
                fullScope.prepareForShutdown();
                fullScope.flushCaches();
                fullScope.destroy();
            });
            if (!coreAlive) {
                android.util.Log.w(TAG, "fullScope teardown timed out; killing core thread");
                safeRun("thread.kill", () -> bg.thread.kill(6));
                return;
            }
            safeOnCore(bg.thread, "localFiles/remoteConfig destroy", () -> {
                localFiles.destroy();
                remoteConfig.destroy();
            });
            safeOnCore(bg.thread, "authScope.destroy", authScope::destroy);
            safeRun("HostWebSocket.close", () -> {
                pubsubWs.close();
                dealerWs1.close();
                dealerWs2.close();
            });
            safeOnCore(bg.thread, "pubsub.destroy", pubsub::destroy);
            safeOnCore(bg.thread, "userDirectory.destroy", userDirectory::destroy);

            // blockingLogout posts to the core thread and waits, so it must run off the core thread.
            safeRun("session.blockingLogout", session::blockingLogout);
            safeOnCore(bg.thread, "session shutdown", () -> {
                session.prepareForShutdown();
                session.destroy();
            });

            // Phase 2: middle OAuth scope.
            safeOnCore(bg.thread, "oauth.destroy", oauth::destroy);

            // Phase 3 & 4: outer background scope + timer thread.
            bg.shutdown();
            android.util.Log.i(TAG, "Orbit core teardown complete");
        }
    }

    static final class BootResult {
        final LiveCore core;
        final PendingLogin pendingLogin;
        final String message;

        BootResult(LiveCore core, PendingLogin pendingLogin, String message) {
            this.core = core;
            this.pendingLogin = pendingLogin;
            this.message = message;
        }

        boolean needsSignIn() {
            return core == null && pendingLogin != null;
        }
    }

    private static LiveCore liveCore;
    private static PendingLogin pendingLogin;

    private AuthProbe() {}

    static synchronized LiveCore currentCore() {
        return liveCore;
    }

    static synchronized PendingLogin currentPendingLogin() {
        return pendingLogin;
    }

    static synchronized void shutdown() {
        shutdownInternal(false);
    }

    static synchronized void signOut() {
        shutdownInternal(true);
    }

    private static void shutdownInternal(boolean removeStoredUser) {
        PendingLogin pending = pendingLogin;
        pendingLogin = null;
        if (pending != null) {
            if (removeStoredUser) {
                try {
                    HostAuthStorage.removeUser(pending.bg.thread, pending.bg.scope.getNativeAuthStorageTransport(), pending.bg.sessionFile);
                } catch (Throwable ignored) {}
                pending.bg.productStateFile.delete();
            }
            pending.shutdown();
        }
        LiveCore core = liveCore;
        liveCore = null;
        if (core != null) {
            core.shutdown(removeStoredUser);
        }
    }

    static synchronized BootResult boot(Context context, String deviceIdOverride) throws Exception {
        if (liveCore != null) {
            return new BootResult(liveCore, null, liveCore.summary);
        }
        BackgroundScope bg;
        if (pendingLogin != null) {
            bg = pendingLogin.bg;
            pendingLogin.login5.cancel();
            pendingLogin = null;
        } else {
            bg = createBackgroundScope(context, deviceIdOverride);
        }

        HostAuthStorage.StoredUser stored = loadOrImportCredentials(context, bg);
        if (stored == null) {
            pendingLogin = new PendingLogin(bg);
            return new BootResult(null, pendingLogin, "Sign in required");
        }

        return finishAuthenticatedBoot(context, bg, stored.username, stored.authBlob, null);
    }

    static synchronized BootResult completeLogin(Context context, String username, byte[] authBlob, String accessToken)
            throws Exception {
        if (liveCore != null) {
            return new BootResult(liveCore, null, liveCore.summary);
        }
        PendingLogin pending = pendingLogin;
        if (pending == null) {
            throw new IllegalStateException("No active sign-in session");
        }
        pendingLogin = null;
        pending.login5.cancel();
        BackgroundScope bg = pending.bg;
        boolean handedOff = false;
        try {
            HostAuthStorage.storeUser(bg.thread, bg.scope.getNativeAuthStorageTransport(), bg.sessionFile, username, authBlob);
            handedOff = true;
            return finishAuthenticatedBoot(context, bg, username, authBlob, accessToken);
        } finally {
            if (!handedOff) {
                bg.shutdown();
            }
        }
    }

    private static BackgroundScope createBackgroundScope(Context context, String deviceIdOverride) throws Exception {
        NativeClassLoader.setClassLoader(AuthProbe.class.getClassLoader());
        // Store Orbit's cache under no-backup app files so Android does not evict offline downloads under storage pressure.
        File cache = directory(context.getNoBackupFilesDir(), "orbit-auth-cache");
        File settings = directory(context.getNoBackupFilesDir(), "orbit-auth");
        File productStateFile = new File(settings, "product-state.pb");
        File sessionFile = HostAuthStorage.sessionFile(context);
        String deviceId = HostAuthStorage.resolveDeviceId(context, deviceIdOverride);

        NativeTimerManagerThreadImpl thread = NativeTimerManagerThreadImpl.create("Orbit Auth");
        boolean ok = false;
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

            // Create coreScope in Stage A so NativePrefs loads/persists settings before checking stored credentials.
            com.spotify.core.coreimpl.NativeApplicationScopeImpl coreScope = onCore(thread, () ->
                    com.spotify.core.coreimpl.NativeApplicationScopeImpl.create(thread, router, prefs,
                            new com.spotify.core.coreimpl.ApplicationScopeConfiguration(cache.getPath(), settings.getPath()),
                            new DroppedEvents(), files));

            Scheduler scheduler = new Scheduler() {
                public void post(Runnable callback) { thread.post(callback); }
            };
            AnalyticsDelegate analytics = new AnalyticsDelegate() {
                public void logEvent(byte[] name, byte[] payload) {}
            };

            ApplicationScopeConfiguration config = new ApplicationScopeConfiguration();
            config.setCachePath(cache.getPath());
            config.setDeviceId(deviceId);
            config.setDeviceHardwareModel(Build.MODEL);
            config.setDefaultHTTPUserAgent("Spotify/9.2.0.2053 Android/" + Build.VERSION.SDK_INT + " (" + Build.MODEL + ")");
            // As Spotify's app does (p/m6l.java): the core obtains its client token itself (clienttoken.spotify.com),
            // which login5 sign-in and some services such as playplay keys expect alongside the access token.
            config.setEnableClientToken(true);

            StubTransport transport = new StubTransport();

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

            NativeConnectivityManager mgr = NativeConnectivityManager.create(router, scheduler, analytics, true);
            com.spotify.settings.settingsimpl.NativeSettings nativeSettings = onCore(thread, () ->
                    com.spotify.settings.settingsimpl.NativeSettings.create(thread, router, prefs, mgr, settings.getPath()));
            runOnCore(thread, () -> nativeSettings.setDelegate(new com.spotify.settings.settings.SettingsDelegate() {
                public void onIncognitoModeDisabledByTimer() {}
            }));
            network = HostNetwork.watch(context, thread, mgr);
            NativeCredentialsStorage creds = PrefsCredentialsStorage.create(prefs, deviceId);
            NativeConnectionTypeProvider ctp = DefaultConnectionTypeProvider.create(mgr);
            NativeConnectivityPolicyProvider cpp = DefaultConnectivityPolicyProvider.create(mgr);
            NativeTrafficSetupImpl traffic = NativeTrafficSetupImpl.create();
            NativeApplicationScope scope = NativeApplicationScope.create(thread, router, analytics, ctp, cpp, creds, config, transport, traffic, files);
            if (scope == null) {
                throw new IllegalStateException("connectivity application scope: null");
            }

            com.spotify.authentication.login5.Login5Configuration login5Config = new com.spotify.authentication.login5.Login5Configuration();
            login5Config.setClientId(config.getClientId());
            login5Config.setDeviceId(deviceId);
            com.spotify.authentication.login5setupimpl.NativeLogin5SetupImpl login5Setup =
                    com.spotify.authentication.login5setupimpl.NativeLogin5SetupImpl.create(login5Config, thread, scope);

            ok = true;
            return new BackgroundScope(deviceId, config.getClientId(), cache, settings, productStateFile, sessionFile,
                    thread, router, prefs, files, mgr, nativeSettings, network, creds, ctp, cpp, traffic,
                    scope, coreScope, login5Setup, analytics);
        } finally {
            if (!ok) {
                if (network != null) network.close();
                try { thread.stop(); } catch (Throwable ignored) {}
                thread.destroy();
            }
        }
    }

    private static HostAuthStorage.StoredUser loadOrImportCredentials(Context context, BackgroundScope bg) {
        File credFile = new File(context.getExternalFilesDir(null), "creds.txt");
        if (credFile.isFile()) {
            try {
                String[] lines = new String(java.nio.file.Files.readAllBytes(credFile.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8).trim().split("\n");
                if (lines.length >= 2) {
                    String username = lines[0].trim();
                    byte[] authBlob = android.util.Base64.decode(lines[1].trim(), android.util.Base64.DEFAULT);
                    HostAuthStorage.storeUser(bg.thread, bg.scope.getNativeAuthStorageTransport(), bg.sessionFile, username, authBlob);
                    android.util.Log.i(TAG, "imported creds.txt into HostAuthStorage for " + username);
                    return new HostAuthStorage.StoredUser(username, authBlob);
                }
            } catch (Throwable error) {
                android.util.Log.w(TAG, "failed to import creds.txt", error);
            }
        }
        try {
            HostAuthStorage.StoredUser stored = HostAuthStorage.getStoredUser(
                    bg.thread, bg.scope.getNativeAuthStorageTransport(), bg.sessionFile);
            if (stored != null) {
                android.util.Log.i(TAG, "loaded stored user from HostAuthStorage: " + stored.username);
            }
            return stored;
        } catch (Throwable error) {
            android.util.Log.w(TAG, "HostAuthStorage.getStoredUser failed", error);
            return null;
        }
    }

    private static BootResult finishAuthenticatedBoot(Context context, BackgroundScope bg,
            String username, byte[] authBlob, String freshAccessToken) throws Exception {
        com.spotify.authentication.oauthsetupimpl.NativeOAuthSetupImpl oauth = null;
        com.spotify.connectivity.auth.NativeSession session = null;
        HostWebSocket pubsubWs = null;
        com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl pubsub = null;
        com.spotify.connectivity.NativeAuthenticatedScope authScope = null;
        com.spotify.remoteconfig.NativeRemoteConfigImpl remoteConfig = null;
        com.spotify.appstorage.userdirectoryimpl.NativeUserDirectoryManagerImpl userDirectory = null;
        com.spotify.localfiles.localfilesimpl.NativeLocalFilesDelegate localFiles = null;
        io.reactivex.rxjava3.subjects.BehaviorSubject<Boolean> foregroundSubject = null;
        com.spotify.offline.NativeForegroundProvider foreground = null;
        HostWebSocket dealerWs1 = null;
        HostWebSocket dealerWs2 = null;
        com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl fullScope = null;
        boolean settingsEntered = false;
        boolean succeeded = false;
        try {
            com.spotify.authentication.credentials.UnencryptedCredentials unenc =
                    new com.spotify.authentication.credentials.UnencryptedCredentials(username, authBlob);

            com.spotify.authentication.login5.Login5Configuration login5Config = new com.spotify.authentication.login5.Login5Configuration();
            login5Config.setClientId(bg.clientId);
            login5Config.setDeviceId(bg.deviceId);

            oauth = com.spotify.authentication.oauthsetupimpl.NativeOAuthSetupImpl.create(
                    login5Config, bg.thread, bg.login5Setup, new com.spotify.authentication.oauth.AccessToken(),
                    unenc, bg.router, bg.scope,
                    new com.spotify.authentication.oauthsetupimpl.Login5BackoffConfig(), false, false);

            Map<String, String> productState = resolveProductState(context, bg.productStateFile, freshAccessToken);
            session = com.spotify.connectivity.auth.NativeSession.createNativeSessionWithoutAp(
                    bg.thread, bg.scope, unenc, oauth, productState, bg.deviceId);
            if (session == null) {
                return new BootResult(null, null, "scope created, session NULL");
            }
            com.spotify.connectivity.auth.NativeSession liveSession = session;
            String canonical = onCore(bg.thread, liveSession::getCanonicalUsername);

            android.util.Log.i(TAG, "session ok (" + canonical + "); creating pubsub");
            pubsubWs = new HostWebSocket(bg.thread);
            pubsub = com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl.create(pubsubWs, bg.thread, oauth, bg.scope);
            com.spotify.connectivity.AuthenticatedScopeConfiguration authConfig = new com.spotify.connectivity.AuthenticatedScopeConfiguration();
            authConfig.setCachePath(bg.cache.getPath());
            authConfig.setClientId(bg.clientId);
            authConfig.setClientVersionLong("9.2.0.2053");
            authConfig.setDeviceId(bg.deviceId);
            authConfig.setWebgateLocale(java.util.Locale.getDefault().toLanguageTag());
            authConfig.setWebgateTimeZone(java.util.TimeZone.getDefault().getID());
            authConfig.setWebgateUserAgentParameterAppPlatform("Android");
            authConfig.setWebgateUserAgentParameterAppVersion("9.2.0.2053");
            authConfig.setWebgateUserAgentParameterOsVersion(String.valueOf(Build.VERSION.SDK_INT));
            authConfig.setWebgateUserAgentParameterExtraInformation(Build.MODEL);
            android.util.Log.i(TAG, "pubsub " + (pubsub != null) + "; creating authenticated scope");
            com.spotify.connectivity.pubsubsetupv2impl.NativePubSubSetupV2Impl livePubsub = pubsub;
            authScope = onCore(bg.thread, () ->
                    com.spotify.connectivity.NativeAuthenticatedScope.create(
                            bg.thread, bg.router, bg.scope, liveSession, livePubsub, bg.analytics, authConfig, bg.files));
            if (authScope == null) {
                return new BootResult(null, null, "session created (" + canonical + "), authenticated scope NULL");
            }

            android.util.Log.i(TAG, "authenticated scope ok; creating full scope");
            File remoteConfigFile = new File(bg.settings, "remote-config.pb");
            remoteConfig = onCore(bg.thread, () ->
                    com.spotify.remoteconfig.NativeRemoteConfigImpl.createInternal(HostRemoteConfig.load(remoteConfigFile)));
            userDirectory = onCore(bg.thread, () ->
                    com.spotify.appstorage.userdirectoryimpl.NativeUserDirectoryManagerImpl.create(canonical, bg.cache.getPath(), bg.settings.getPath()));

            com.spotify.core.corefullimpl.FullAuthenticatedScopeConfiguration fullConfig = new com.spotify.core.corefullimpl.FullAuthenticatedScopeConfiguration();
            fullConfig.setBrand(Build.BRAND);
            fullConfig.setCachePath(bg.cache.getPath());
            fullConfig.setCanPlay(true);
            fullConfig.setClientId(bg.clientId);
            fullConfig.setConnectDiscoveryEnabled(true);
            fullConfig.setDescription("android");
            fullConfig.setDescriptionShort("android");
            fullConfig.setDeviceId(bg.deviceId);
            fullConfig.setDeviceModelName("Android");
            fullConfig.setDeviceName("Spatch " + Build.MODEL);
            fullConfig.setDeviceType(3);
            fullConfig.setEnableRemoteSleepTimer(true);
            fullConfig.setLocale(java.util.Locale.getDefault().toLanguageTag());
            fullConfig.setModel(Build.MODEL);
            fullConfig.setNativeBundleId("full");
            fullConfig.setSettingsPath(bg.settings.getPath());
            fullConfig.setVersionName("9.2.0.2053");
            fullConfig.setVersionNumber(920002053);
            fullConfig.setVolumeSteps(32);

            localFiles = com.spotify.localfiles.localfilesimpl.NativeLocalFilesDelegate.noop();
            com.spotify.offline.NativeOfflinePluginRegistry plugins = new com.spotify.offline.NativeOfflinePluginRegistry(java.util.Collections.emptyList());
            foregroundSubject = io.reactivex.rxjava3.subjects.BehaviorSubject.createDefault(true);
            foreground = new com.spotify.offline.NativeForegroundProvider(foregroundSubject);
            com.spotify.esperanto.esperanto.Transport location = new SingleOnlyTransport(new byte[]{0x08, 0x02});
            dealerWs1 = new HostWebSocket(bg.thread);
            dealerWs2 = new HostWebSocket(bg.thread);
            com.spotify.native_crypto.NativeCryptoProvider crypto = com.spotify.native_crypto.NativeCryptoProvider.createIfSupported();
            com.spotify.connectivity.NativeAuthenticatedScope liveAuthScope = authScope;
            com.spotify.remoteconfig.NativeRemoteConfigImpl liveRemoteConfig = remoteConfig;
            com.spotify.appstorage.userdirectoryimpl.NativeUserDirectoryManagerImpl liveUserDir = userDirectory;
            com.spotify.localfiles.localfilesimpl.NativeLocalFilesDelegate liveLocalFiles = localFiles;
            com.spotify.offline.NativeForegroundProvider liveForeground = foreground;
            HostWebSocket liveDealer1 = dealerWs1;
            HostWebSocket liveDealer2 = dealerWs2;
            fullScope = onCore(bg.thread, () ->
                    com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl.create(bg.thread, bg.router, bg.prefs, liveRemoteConfig, bg.mgr,
                            bg.scope, liveSession, liveAuthScope, bg.coreScope, liveLocalFiles, liveUserDir, fullConfig, plugins, liveForeground, bg.files,
                            null, location, liveDealer1, liveDealer2, crypto));
            if (fullScope == null) {
                return new BootResult(null, null, "authenticated scope created (" + canonical + "), full scope NULL");
            }
            com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl liveFullScope = fullScope;
            runOnCore(bg.thread, () -> bg.nativeSettings.enterAuthenticatedScope(liveFullScope, liveSession));
            settingsEntered = true;
            HostRemoteConfig.refresh(remoteConfigFile);
            refreshProductStateAsync(bg.productStateFile);

            RouterTransport routerTransport = new RouterTransport(bg.thread, bg.router);
            spatch.CoreBridge.install(routerTransport);
            spatch.CoreBridge.installWebgate(new HostWebgate());

            String summary = "FULL SCOPE CREATED. getCanonicalUsername=" + canonical
                    + " (crypto " + (crypto != null) + ", product state " + productState.size() + " keys)";
            liveCore = new LiveCore(bg, canonical, routerTransport, summary,
                    oauth, session, pubsubWs, dealerWs1, dealerWs2, pubsub, authScope,
                    remoteConfig, userDirectory, localFiles, plugins, foreground, foregroundSubject, crypto, fullScope);
            succeeded = true;
            return new BootResult(liveCore, null, summary);
        } finally {
            if (!succeeded) {
                if (foregroundSubject != null) safeRun("foregroundSubject.onComplete", foregroundSubject::onComplete);
                if (foreground != null) safeRun("NativeForegroundProvider.stop", foreground::stop);
                if (fullScope != null) {
                    com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl fs = fullScope;
                    boolean exitSettings = settingsEntered;
                    safeOnCore(bg.thread, "partial fullScope teardown", () -> {
                        if (exitSettings) bg.nativeSettings.exitAuthenticatedScope();
                        fs.prepareForShutdown();
                        fs.flushCaches();
                        fs.destroy();
                    });
                }
                if (localFiles != null) safeOnCore(bg.thread, "localFiles.destroy", localFiles::destroy);
                if (remoteConfig != null) safeOnCore(bg.thread, "remoteConfig.destroy", remoteConfig::destroy);
                if (authScope != null) safeOnCore(bg.thread, "authScope.destroy", authScope::destroy);
                if (pubsubWs != null) safeRun("pubsubWs.close", pubsubWs::close);
                if (dealerWs1 != null) safeRun("dealerWs1.close", dealerWs1::close);
                if (dealerWs2 != null) safeRun("dealerWs2.close", dealerWs2::close);
                if (pubsub != null) safeOnCore(bg.thread, "pubsub.destroy", pubsub::destroy);
                if (userDirectory != null) safeOnCore(bg.thread, "userDirectory.destroy", userDirectory::destroy);
                if (session != null) {
                    com.spotify.connectivity.auth.NativeSession s = session;
                    safeOnCore(bg.thread, "session shutdown", () -> {
                        s.prepareForShutdown();
                        s.destroy();
                    });
                }
                if (oauth != null) safeOnCore(bg.thread, "oauth.destroy", oauth::destroy);
                bg.shutdown();
            }
        }
    }

    private static Map<String, String> resolveProductState(Context context, File cacheFile, String freshAccessToken) {
        if (freshAccessToken != null && !freshAccessToken.isEmpty()) {
            Map<String, String> fetched = HostProductState.fetchAndCache(freshAccessToken, cacheFile);
            if (!fetched.isEmpty()) return fetched;
        }
        Map<String, String> cached = HostProductState.loadCached(cacheFile);
        if (!cached.isEmpty()) {
            android.util.Log.i(TAG, "product state: loaded " + cached.size() + " cached attributes");
            return cached;
        }
        Map<String, String> fromFile = new java.util.HashMap<>();
        File stateFile = new File(context.getExternalFilesDir(null), "product-state.txt");
        if (stateFile.isFile()) {
            try {
                for (String line : java.nio.file.Files.readAllLines(stateFile.toPath())) {
                    int eq = line.indexOf(" = ");
                    if (eq > 0) fromFile.put(line.substring(0, eq).trim(), line.substring(eq + 3));
                }
            } catch (IOException ignored) {}
        }
        if (!fromFile.isEmpty()) return fromFile;

        fromFile.put("type", "premium");
        fromFile.put("catalogue", "premium");
        fromFile.put("filter-explicit-content", "0");
        return fromFile;
    }

    // Refreshes the cached Product State map once Orbit obtains a live bearer token from OAuth.
    private static void refreshProductStateAsync(File cacheFile) {
        new Thread(() -> {
            long deadline = System.currentTimeMillis() + 10_000L;
            String bearer = OrbitHttp.bearer;
            while ((bearer == null || bearer.isEmpty()) && System.currentTimeMillis() < deadline) {
                try { Thread.sleep(250); } catch (InterruptedException ignored) { return; }
                bearer = OrbitHttp.bearer;
            }
            if (bearer != null && !bearer.isEmpty()) {
                HostProductState.fetchAndCache(bearer, cacheFile);
            }
        }, "Orbit product-state").start();
    }

    private static final class DroppedEvents implements com.spotify.eventsender.api.EventSenderCoreBridge {
        @Override public void queueMetricsDataSnapshotForSending(byte[] eventName, byte[] payload) {}

        @Override public int send(byte[] eventName, byte[] payload, byte[] username, com.spotify.eventsender.api.EventPersistedCallback callback) {
            return 0;
        }
    }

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

    private static boolean runOnCoreBounded(NativeTimerManagerThreadImpl thread, String label, long timeoutMs, Runnable action) {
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

    private static void safeOnCore(NativeTimerManagerThreadImpl thread, String label, Runnable action) {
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

    private static File directory(File parent, String name) throws IOException {
        File directory = new File(parent, name);
        if (!directory.mkdirs() && !directory.isDirectory()) throw new IOException("Could not create " + directory);
        return directory;
    }
}
