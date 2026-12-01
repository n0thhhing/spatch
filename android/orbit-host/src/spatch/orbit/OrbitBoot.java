package spatch.orbit;

import android.content.Context;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.core.coreimpl.ApplicationScopeConfiguration;
import com.spotify.core.coreimpl.NativeApplicationScopeImpl;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.cosmos.cosmosimpl.Scheduler;
import com.spotify.esperanto.esperanto.Transport;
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
import java.util.concurrent.Callable;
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
                return probeRouter(thread, config, context, cache.getPath());
            } finally {
                thread.stop();
            }
        } finally {
            thread.destroy();
        }
    }

    private static String probeRouter(NativeTimerManagerThreadImpl thread, ApplicationScopeConfiguration config,
            Context context, String cachePath) throws Exception {
        NativeRouter router = onCore(thread, NativeRouter::create);
        try {
            runOnCore(thread, () -> router.initializeScheduling(new Scheduler() {
                @Override public boolean isOnSchedulerThread() {
                    return thread.isCurrentThread();
                }
                @Override public void post(Runnable callback) {
                    thread.post(callback);
                }
            }));
            try {
                return probeScope(thread, router, config, context, cachePath);
            } finally {
                runOnCore(thread, router::deinitializeScheduling);
            }
        } finally {
            runOnCore(thread, router::destroy);
        }
    }

    private static String probeScope(NativeTimerManagerThreadImpl thread, NativeRouter router,
            ApplicationScopeConfiguration config, Context context, String cachePath) throws Exception {
        NativePrefs prefs = onCore(thread, NativePrefs::create);
        try {
            NativeFileIO files = onCore(thread, NativeFileIOImpl::create);
            try {
                NativeApplicationScopeImpl scope = Objects.requireNonNull(
                        onCore(thread, () -> NativeApplicationScopeImpl.create(
                                thread, router, prefs, config, new OfflineEvents(), files)),
                        "Orbit did not create an application scope");
                String serverTime;
                try {
                    serverTime = probeServerTime(thread, scope);
                } finally {
                    runOnCore(thread, () -> {
                        try {
                            scope.prepareForShutdown();
                        } finally {
                            scope.destroy();
                        }
                    });
                }
                String login5 = onCore(thread, () -> Login5Probe.run(context, cachePath, thread, router, prefs, files));
                return serverTime + "\n" + login5;
            } finally {
                runOnCore(thread, files::destroy);
            }
        } finally {
            runOnCore(thread, prefs::destroy);
        }
    }

    private static String probeServerTime(NativeTimerManagerThreadImpl thread, NativeApplicationScopeImpl scope)
            throws Exception {
        FirstReply first = new FirstReply();
        try {
            runOnCore(thread, () -> {
                byte[] cacheId = scope.getCacheId();
                byte[] cacheSalt = scope.getCacheSalt();
                if (cacheId == null || cacheId.length == 0 || cacheSalt == null || cacheSalt.length == 0) {
                    throw new IllegalStateException("Orbit returned empty cache identity data");
                }
                Transport transport = scope.serverTimeTransport();
                if (!(transport instanceof NativeTransport)) {
                    throw new IllegalStateException("Orbit did not provide a native server-time transport");
                }
                ((NativeTransport) transport).subscribe(first, ServerTime.SERVICE, ServerTime.METHOD, new byte[0]);
            });
            byte[] reply = first.await();
            return "serverTime returned " + reply.length + " bytes, currentTimeMillis=" + ServerTime.currentTimeMillis(reply);
        } finally {
            runOnCore(thread, first::close);
        }
    }

    private static <T> T onCore(NativeTimerManagerThreadImpl thread, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(() -> {
            if (!thread.isCurrentThread()) {
                throw new IllegalStateException("Orbit task ran outside its core thread");
            }
            return action.call();
        });
        thread.post(task);
        return task.get();
    }

    private static void runOnCore(NativeTimerManagerThreadImpl thread, Runnable action) throws Exception {
        onCore(thread, () -> {
            action.run();
            return null;
        });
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
