package spatch.orbit;

import static spatch.orbit.OrbitBoot.onCore;
import static spatch.orbit.OrbitBoot.runOnCore;

import android.content.Context;
import android.util.Log;
import com.spotify.appstorage.userdirectoryimpl.NativeUserDirectoryManagerImpl;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.connectivity.NativeApplicationScope;
import com.spotify.connectivity.NativeAuthenticatedScope;
import com.spotify.connectivity.auth.NativeSession;
import com.spotify.connectivity.connectivitysdkpolicyimpl.NativeConnectivityManager;
import com.spotify.core.corefullimpl.FullAuthenticatedScopeConfiguration;
import com.spotify.core.corefullimpl.NativeFullAuthenticatedScopeImpl;
import com.spotify.core.coreimpl.NativeApplicationScopeImpl;
import com.spotify.cosmos.cosmos.Request;
import com.spotify.cosmos.cosmos.ResolveCallback;
import com.spotify.cosmos.cosmos.Response;
import com.spotify.cosmos.cosmosimpl.NativeLifetime;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperanto.Transport;
import com.spotify.fileaccess.fileio.NativeFileIO;
import com.spotify.localfiles.localfilesimpl.NativeLocalFilesDelegate;
import com.spotify.offline.NativeForegroundProvider;
import com.spotify.offline.NativeOfflinePluginRegistry;
import com.spotify.prefs.prefsimpl.NativePrefs;
import com.spotify.playbacknative.AudioDriver;
import com.spotify.remoteconfig.NativeRemoteConfigImpl;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

final class PlaybackProbe {
    private static final String TAG = "SpatchOrbit";
    private static final String TITLE = "Tone";
    private static final String ARTIST = "Spatch";
    private static final String ALBUM = "Fixture";
    private static final int DURATION = 4;
    private static final int MEDIA_STORE_SOURCE = 5;
    private static final int MINIMUM_RENDERED_FRAMES = 175_000;
    private static final String VERIFIED = "Orbit played the local test track through AudioTrack";
    private static final String TRACK = "spotify:local:" + ARTIST + ":" + ALBUM + ":" + TITLE + ":" + DURATION;
    private static final String LOCAL_FILES = "sp://esperanto/spotify.local_files_esperanto.proto.LocalFiles/";
    private static final String PLAYER = "sp://esperanto/spotify.player.esperanto.proto.ContextPlayer/";
    private final Context context;
    private final File cache;
    private final NativePrefs prefs;
    private final NativeApplicationScopeImpl core;

    PlaybackProbe(Context context, File cache, NativePrefs prefs, NativeApplicationScopeImpl core) {
        this.context = context;
        this.cache = cache;
        this.prefs = prefs;
        this.core = core;
    }

    void run(NativeTimerManagerThreadImpl thread, NativeRouter router, NativeConnectivityManager connectivity,
            NativeApplicationScope scope, NativeSession session, NativeAuthenticatedScope authenticated,
            NativeFileIO files, String username, String clientId, String deviceId) throws Exception {
        Path workspace = Files.createTempDirectory(cache.toPath(), "orbit-playback-");
        Path track = workspace.resolve("orbit-tone.mp3");
        try {
            try (InputStream fixture = context.getAssets().open("orbit-tone.mp3")) {
                Files.copy(fixture, track);
            }
            verify(thread, router, connectivity, scope, session, authenticated, files, username, clientId, deviceId, track.toFile());
        } finally {
            try (Stream<Path> paths = Files.walk(workspace)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    private void verify(NativeTimerManagerThreadImpl thread, NativeRouter router, NativeConnectivityManager connectivity,
            NativeApplicationScope scope, NativeSession session, NativeAuthenticatedScope authenticated,
            NativeFileIO files, String username, String clientId, String deviceId, File track) throws Exception {
        Transport idle = new OfflineTransport(null);
        Transport location = new OfflineTransport(new byte[]{8, 2});
        NativeRemoteConfigImpl config = Objects.requireNonNull(onCore(thread,
                () -> NativeRemoteConfigImpl.createInternal(idle)), "Orbit did not create remote config");
        try {
            NativeUserDirectoryManagerImpl directory = Objects.requireNonNull(onCore(thread,
                    () -> NativeUserDirectoryManagerImpl.create(username, track.getParent(), track.getParent())),
                    "Orbit did not create the fixture user directory");
            try {
                NativeLocalFilesDelegate local = Objects.requireNonNull(onCore(thread,
                        () -> NativeLocalFilesDelegate.create(context, new LocalReader(track), new NoArtwork())),
                        "Orbit did not create the local file delegate");
                try {
                    FullAuthenticatedScopeConfiguration fullConfig = new FullAuthenticatedScopeConfiguration(
                            clientId, deviceId, track.getParent(), track.getParent());
                    NativeFullAuthenticatedScopeImpl full = Objects.requireNonNull(onCore(thread,
                            () -> NativeFullAuthenticatedScopeImpl.create(thread, router, prefs, config, connectivity,
                                    scope, session, authenticated, core, local, directory, fullConfig,
                                    new NativeOfflinePluginRegistry(), new NativeForegroundProvider(), files,
                                    null, location, idle, idle, null)), "Orbit did not create the playback scope");
                    try {
                        play(thread, router, track);
                    } finally {
                        runOnCore(thread, () -> {
                            try {
                                full.prepareForShutdown();
                            } finally {
                                full.destroy();
                            }
                        });
                    }
                    if (AudioDriver.isOutputOpen()) {
                        throw new IOException("Orbit left AudioTrack open after playback scope shutdown");
                    }
                } finally {
                    runOnCore(thread, local::destroy);
                }
            } finally {
                runOnCore(thread, directory::destroy);
            }
        } finally {
            runOnCore(thread, config::destroy);
        }
    }

    private static void play(NativeTimerManagerThreadImpl thread, NativeRouter router, File track) throws Exception {
        ByteArrayOutputStream source = new ByteArrayOutputStream();
        ProbeProto.number(source, 1, MEDIA_STORE_SOURCE);
        ProbeProto.number(source, 2, 1);
        send(thread, router, LOCAL_FILES + "MutateDefaultSource", source.toByteArray());
        send(thread, router, LOCAL_FILES + "NotifyDefaultSources", new byte[0]);

        ByteArrayOutputStream query = new ByteArrayOutputStream();
        string(query, 1, TRACK);
        boolean indexed = false;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            byte[] path = send(thread, router, LOCAL_FILES + "GetLocalFilePath", query.toByteArray());
            indexed = path.length > 0 && track.getPath().equals(
                    new String(ProbeProto.onlyMessage(path, 1), StandardCharsets.UTF_8));
            if (!indexed) Thread.sleep(25);
        } while (!indexed && System.nanoTime() < deadline);
        if (!indexed) throw new IOException("Orbit did not index the private local test track");

        AudioDriver.resetObservation();
        try {
            if (send(thread, router, PLAYER + "Play", playRequest()).length != 0) {
                throw new IOException("Orbit rejected the local play request");
            }
            long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            int rendered;
            do {
                Thread.sleep(20);
                rendered = AudioDriver.renderedSignalFrames();
            } while (rendered < MINIMUM_RENDERED_FRAMES && System.nanoTime() < timeout);
            if (rendered < MINIMUM_RENDERED_FRAMES) {
                throw new IOException("AudioTrack rendered only " + rendered + " frames of the local track");
            }
            Log.i(TAG, VERIFIED + " (" + rendered + " PCM frames)");
        } finally {
            send(thread, router, PLAYER + "Pause", new byte[0]);
        }
    }

    private static byte[] send(NativeTimerManagerThreadImpl thread, NativeRouter router, String method, byte[] bytes)
            throws Exception {
        CompletableFuture<Response> reply = new CompletableFuture<>();
        NativeLifetime lifetime = (NativeLifetime) onCore(thread,
                () -> router.resolve(new Request("POST", method, bytes), new ResolveCallback() {
                    @Override public void onError(Throwable error) { reply.completeExceptionally(error); }
                    @Override public void onResolved(Response result) { reply.complete(result); }
                }));
        try {
            Response result = reply.get(5, TimeUnit.SECONDS);
            if (result.status != 200) throw new IOException(method + " returned Cosmos status " + result.status);
            return result.body == null ? new byte[0] : result.body;
        } finally {
            if (lifetime != null) runOnCore(thread, lifetime::destroy);
        }
    }

    private static byte[] playRequest() {
        ByteArrayOutputStream track = new ByteArrayOutputStream();
        string(track, 1, TRACK);
        ByteArrayOutputStream page = new ByteArrayOutputStream();
        ProbeProto.bytes(page, 1, track.toByteArray());
        ByteArrayOutputStream context = new ByteArrayOutputStream();
        ProbeProto.bytes(context, 1, page.toByteArray());
        string(context, 3, "spotify:local-files");
        ByteArrayOutputStream origin = new ByteArrayOutputStream();
        string(origin, 1, "spatch.orbit");
        ByteArrayOutputStream prepare = new ByteArrayOutputStream();
        ProbeProto.bytes(prepare, 1, context.toByteArray());
        ProbeProto.bytes(prepare, 3, origin.toByteArray());
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        ProbeProto.bytes(request, 1, prepare.toByteArray());
        ProbeProto.bytes(request, 4, new byte[0]);
        return request.toByteArray();
    }

    private static void string(ByteArrayOutputStream output, int field, String value) {
        ProbeProto.bytes(output, field, value.getBytes(StandardCharsets.UTF_8));
    }

    private static final class OfflineTransport implements Transport {
        private final byte[] singleReply;

        OfflineTransport(byte[] singleReply) { this.singleReply = singleReply; }

        @Override public byte[] callSync(String service, String method, byte[] request) { return new byte[0]; }

        @Override public Single<byte[]> callSingle(String service, String method, byte[] request) {
            return singleReply == null ? Single.never() : Single.just(singleReply.clone());
        }

        @Override public Observable<byte[]> callStream(String service, String method, byte[] request) {
            return Observable.never();
        }
    }

    public static final class LocalReader {
        private final File track;

        LocalReader(File track) { this.track = track; }

        public byte[] runQuery() {
            ByteArrayOutputStream metadata = new ByteArrayOutputStream();
            string(metadata, 1, TITLE);
            string(metadata, 2, ALBUM);
            string(metadata, 3, ARTIST);
            ProbeProto.number(metadata, 4, DURATION);
            ByteArrayOutputStream file = new ByteArrayOutputStream();
            string(file, 1, track.getPath());
            ProbeProto.bytes(file, 2, metadata.toByteArray());
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            ProbeProto.bytes(result, 1, file.toByteArray());
            return result.toByteArray();
        }

        private native void freeHandle(long handle);
        private native void prepareForShutdown(long handle);
        private native void onChange(long handle);
        public void setCancelled(boolean cancelled) {}
        private long handle;

        public synchronized void startListening(long next) {
            stopListening();
            handle = next;
        }

        public synchronized void stopListening() {
            if (handle != 0) {
                prepareForShutdown(handle);
                freeHandle(handle);
                handle = 0;
            }
        }
        public void triggerScan(String path) {}
    }

    public static final class NoArtwork {
        public byte[] loadImage(String path) { return new byte[0]; }
    }
}
