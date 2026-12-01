package spatch.orbit;

import android.content.Context;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.core.coreimpl.ApplicationScopeConfiguration;
import com.spotify.core.coreimpl.NativeApplicationScopeImpl;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.cosmos.cosmosimpl.Scheduler;
import com.spotify.esperanto.esperantoimpl.NativeTransport;
import com.spotify.eventsender.api.EventPersistedCallback;
import com.spotify.eventsender.api.EventSenderCoreBridge;
import com.spotify.fileaccess.fileio.NativeFileIO;
import com.spotify.fileaccess.fileioimpl.NativeFileIOImpl;
import com.spotify.jvm.jni.NativeClassLoader;
import com.spotify.prefs.prefsimpl.NativePrefs;
import java.io.File;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.FutureTask;

final class OrbitBoot {
    private OrbitBoot() {}

    static synchronized String probe(Context context) throws Exception {
        NativeClassLoader.setClassLoader(OrbitBoot.class.getClassLoader());
        File cache = directory(context.getCacheDir(), "orbit");
        File settings = directory(context.getNoBackupFilesDir(), "orbit");
        ApplicationScopeConfiguration config = new ApplicationScopeConfiguration(cache.getPath(), settings.getPath());

        NativeTimerManagerThreadImpl thread = NativeTimerManagerThreadImpl.create("Orbit Core");
        try {
            thread.start();
            try {
                FutureTask<String> task = new FutureTask<>(() -> probeOnCoreThread(thread, config));
                thread.post(task);
                return task.get();
            } finally {
                thread.stop();
            }
        } finally {
            thread.destroy();
        }
    }

    private static String probeOnCoreThread(NativeTimerManagerThreadImpl thread, ApplicationScopeConfiguration config) {
        if (!thread.isCurrentThread()) {
            throw new IllegalStateException("Orbit task ran outside its core thread");
        }
        NativeRouter router = NativeRouter.create();
        try {
            router.initializeScheduling(new Scheduler() {
                @Override public boolean isOnSchedulerThread() {
                    return thread.isCurrentThread();
                }
                @Override public void post(Runnable callback) {
                    thread.post(callback);
                }
            });
            try {
                return probeScope(thread, router, config);
            } finally {
                router.deinitializeScheduling();
            }
        } finally {
            router.destroy();
        }
    }

    private static String probeScope(NativeTimerManagerThreadImpl thread, NativeRouter router,
            ApplicationScopeConfiguration config) {
        NativePrefs prefs = NativePrefs.create();
        try {
            NativeFileIO files = NativeFileIOImpl.create();
            try {
                NativeApplicationScopeImpl scope = Objects.requireNonNull(
                        NativeApplicationScopeImpl.create(thread, router, prefs, config, new OfflineEvents(), files),
                        "Orbit did not create an application scope");
                try {
                    byte[] cacheId = scope.getCacheId();
                    byte[] cacheSalt = scope.getCacheSalt();
                    if (cacheId == null || cacheId.length == 0 || cacheSalt == null || cacheSalt.length == 0) {
                        throw new IllegalStateException("Orbit returned empty cache identity data");
                    }
                    if (!(scope.serverTimeTransport() instanceof NativeTransport)) {
                        throw new IllegalStateException("Orbit did not provide a native server-time transport");
                    }
                    return "Cache ID " + cacheId.length + " bytes, cache salt " + cacheSalt.length + " bytes";
                } finally {
                    try {
                        scope.prepareForShutdown();
                    } finally {
                        scope.destroy();
                    }
                }
            } finally {
                files.destroy();
            }
        } finally {
            prefs.destroy();
        }
    }

    private static File directory(File parent, String name) throws IOException {
        File directory = new File(parent, name);
        if (!directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Could not create " + directory);
        }
        return directory;
    }

    private static final class OfflineEvents implements EventSenderCoreBridge {
        @Override public void queueMetricsDataSnapshotForSending(byte[] eventName, byte[] payload) {
            // The offline probe has no event transport.
        }

        @Override public int send(byte[] eventName, byte[] payload, byte[] username, EventPersistedCallback callback) {
            throw new UnsupportedOperationException("Event publishing is unavailable in the offline probe");
        }
    }
}
