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
import com.spotify.playbacknative.MediaCodecFileDecompressor;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;

final class PlaybackProbe {
    private static final String TAG = "SpatchOrbit";
    private static final String ARTIST = "Spatch";
    private static final String ALBUM = "Fixture";
    private static final int DURATION = 4;
    private static final int MEDIA_STORE_SOURCE = 5;
    private static final int MINIMUM_RENDERED_FRAMES = 175_000;
    private static final byte[] EMPTY = new byte[0];
    private static final int FRAMES_PER_TENTH_SECOND = 4_410;
    private static final int FORWARD_SEEK_MS = 2_000;
    private static final int VOLUME_QUARTER = 16_384;
    private static final int VOLUME_HALF = 32_768;
    private static final String VOLUME = "sp://esperanto/spotify.connect.esperanto.proto.ConnectVolumeService/";
    private static final int TRANSITION_SEEK_MS = 3_000;
    private static final String VERIFIED = "Orbit played the local test track through AudioTrack";
    private static final String LOCAL_FILES = "sp://esperanto/spotify.local_files_esperanto.proto.LocalFiles/";
    private static final String QUEUE_DELIMITER = "spotify:delimiter";
    private static final String PLAYER = "sp://esperanto/spotify.player.esperanto.proto.ContextPlayer/";
    private final Context context;
    private final File cache;
    private final NativePrefs prefs;
    private final NativeApplicationScopeImpl core;

    private enum FixtureTrack {
        TONE("Tone", "orbit-tone.mp3", 440),
        HIGH_TONE("HighTone", "orbit-high-tone.mp3", 880);

        final String title;
        final String asset;
        final int frequency;
        final String uri;

        FixtureTrack(String title, String asset, int frequency) {
            this.title = title;
            this.asset = asset;
            this.frequency = frequency;
            uri = "spotify:local:" + ARTIST + ":" + ALBUM + ":" + title + ":" + DURATION;
        }
    }

    private enum RepeatMode {
        OFF(false, false),
        ONE(true, true),
        ALL(false, true);

        final boolean track;
        final boolean context;

        RepeatMode(boolean track, boolean context) {
            this.track = track;
            this.context = context;
        }
    }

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
        try {
            for (FixtureTrack track : FixtureTrack.values()) {
                try (InputStream fixture = context.getAssets().open(track.asset)) {
                    Files.copy(fixture, workspace.resolve(track.asset));
                }
            }
            verify(thread, router, connectivity, scope, session, authenticated, files,
                    username, clientId, deviceId, workspace.toFile());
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
            NativeFileIO files, String username, String clientId, String deviceId, File workspace) throws Exception {
        Transport idle = new OfflineTransport(null);
        Transport location = new OfflineTransport(new byte[]{8, 2});
        NativeRemoteConfigImpl config = Objects.requireNonNull(onCore(thread,
                () -> NativeRemoteConfigImpl.createInternal(idle)), "Orbit did not create remote config");
        try {
            NativeUserDirectoryManagerImpl directory = Objects.requireNonNull(onCore(thread,
                    () -> NativeUserDirectoryManagerImpl.create(username, workspace.getPath(), workspace.getPath())),
                    "Orbit did not create the fixture user directory");
            try {
                NativeLocalFilesDelegate local = Objects.requireNonNull(onCore(thread,
                        () -> NativeLocalFilesDelegate.create(context, new LocalReader(workspace), new NoArtwork())),
                        "Orbit did not create the local file delegate");
                try {
                    FullAuthenticatedScopeConfiguration fullConfig = new FullAuthenticatedScopeConfiguration(
                            clientId, deviceId, workspace.getPath(), workspace.getPath());
                    NativeFullAuthenticatedScopeImpl full = Objects.requireNonNull(onCore(thread,
                            () -> NativeFullAuthenticatedScopeImpl.create(thread, router, prefs, config, connectivity,
                                    scope, session, authenticated, core, local, directory, fullConfig,
                                    new NativeOfflinePluginRegistry(), new NativeForegroundProvider(), files,
                                    null, location, idle, idle, null)), "Orbit did not create the playback scope");
                    try {
                        play(thread, router, workspace);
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

    private static void play(NativeTimerManagerThreadImpl thread, NativeRouter router, File workspace) throws Exception {
        ByteArrayOutputStream source = new ByteArrayOutputStream();
        ProbeProto.number(source, 1, MEDIA_STORE_SOURCE);
        ProbeProto.number(source, 2, 1);
        send(thread, router, LOCAL_FILES + "MutateDefaultSource", source.toByteArray());
        send(thread, router, LOCAL_FILES + "NotifyDefaultSources", new byte[0]);

        for (FixtureTrack track : FixtureTrack.values()) verifyIndexed(thread, router, workspace, track);

        AudioDriver.resetObservation();
        try (PlayerStream<PlayerState> states = new PlayerStream<>(thread, router, "GetState", PlayerState::read);
                PlayerStream<QueueState> queue = new PlayerStream<>(thread, router, "GetQueue", QueueState::read)) {
            try {
                command(thread, router, "Play", playRequest(FixtureTrack.TONE));
                states.await("initial playback", state -> state.playing(FixtureTrack.TONE));
                verifyQueueAndSkip(thread, router, states, queue);
                awaitAudio("initial playback", () -> AudioDriver.renderedSignalFrames() >= 22_050);

                command(thread, router, "Pause", EMPTY);
                PlayerState paused = states.await("pause", state -> state.isTrack(FixtureTrack.TONE) && state.paused);
                int heldFrame = awaitStillOutput("pause", AudioDriver::isOutputPaused);
                Log.i(TAG, "Orbit pause verified at " + paused.positionMs + " ms with a stationary playback head");

                command(thread, router, "Resume", EMPTY);
                PlayerState resumed = states.await("resume", state -> state.playing(FixtureTrack.TONE)
                        && state.positionMs >= 250 && state.positionMs <= 1_000);
                awaitAudio("resume", () -> AudioDriver.playbackHeadFrames() >= heldFrame + FRAMES_PER_TENTH_SECOND);
                Log.i(TAG, "Orbit resume verified at " + resumed.positionMs + " ms with an advancing playback head");

                PlayerState forward = seek(thread, router, states, FixtureTrack.TONE, FORWARD_SEEK_MS);
                PlayerState rewind = seek(thread, router, states, FixtureTrack.TONE, 0);
                Log.i(TAG, "Orbit seek verified from " + resumed.positionMs + " ms to "
                        + forward.positionMs + " ms and back to " + rewind.positionMs + " ms");

                queueHighTone(thread, router, queue);
                awaitAudio("playback after seek", () -> AudioDriver.renderedSignalFrames() >= MINIMUM_RENDERED_FRAMES);
                Log.i(TAG, VERIFIED + " (" + AudioDriver.renderedSignalFrames() + " PCM frames)");
                int highTone = awaitQueuedHighTone(states, queue, "automatic advance to HighTone");
                Log.i(TAG, "Orbit automatic advance verified. Tone reached the end and HighTone rendered "
                        + highTone + " Hz without a skip command");
                verifyQueueEnd(states, queue);
                verifyRepeat(thread, router, states);
                verifyShuffle(thread, router, states);
                verifyVolume(thread, router);
            } finally {
                send(thread, router, PLAYER + "Pause", EMPTY);
            }
        }
    }

    private static void verifyIndexed(NativeTimerManagerThreadImpl thread, NativeRouter router,
            File workspace, FixtureTrack track) throws Exception {
        ByteArrayOutputStream query = new ByteArrayOutputStream();
        string(query, 1, track.uri);
        String expected = new File(workspace, track.asset).getPath();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            byte[] path = send(thread, router, LOCAL_FILES + "GetLocalFilePath", query.toByteArray());
            if (path.length > 0 && expected.equals(new String(ProbeProto.onlyMessage(path, 1), StandardCharsets.UTF_8))) {
                return;
            }
            Thread.sleep(25);
        } while (System.nanoTime() < deadline);
        throw new IOException("Orbit did not index " + track.title);
    }

    private static void verifyQueueAndSkip(NativeTimerManagerThreadImpl thread, NativeRouter router,
            PlayerStream<PlayerState> states, PlayerStream<QueueState> queue) throws Exception {
        awaitTone(FixtureTrack.TONE);
        queue.await("the initial queue", state -> FixtureTrack.TONE.uri.equals(state.current) && QUEUE_DELIMITER.equals(state.next));
        queueHighTone(thread, router, queue);
        Log.i(TAG, "Orbit queue verified: HighTone is next while Tone is current");

        command(thread, router, "SkipNext", EMPTY);
        int highTone = awaitQueuedHighTone(states, queue, "skip next to HighTone");
        awaitAudio("HighTone played before skip previous", () -> AudioDriver.playbackHeadFrames() >= 3 * FRAMES_PER_TENTH_SECOND);

        AudioDriver.resetObservation();
        command(thread, router, "SkipPrev", EMPTY);
        PlayerState previous = states.await("skip previous to Tone", state -> state.isTrack(FixtureTrack.TONE));
        queue.await("Tone current after skip previous", state -> FixtureTrack.TONE.uri.equals(state.current));
        if (previous.paused) command(thread, router, "Resume", EMPTY);
        if (!previous.playing(FixtureTrack.TONE)) {
            states.await("playing Tone after skip previous", state -> state.playing(FixtureTrack.TONE));
        }
        int tone = awaitTone(FixtureTrack.TONE);
        Log.i(TAG, "Orbit skip verified: Next rendered " + highTone + " Hz and Previous selected Tone at " + tone
                + " Hz" + (previous.paused ? " after Resume" : ""));
    }

    private static void queueHighTone(NativeTimerManagerThreadImpl thread, NativeRouter router,
            PlayerStream<QueueState> queue) throws Exception {
        ByteArrayOutputStream add = new ByteArrayOutputStream();
        ProbeProto.bytes(add, 1, contextTrack(FixtureTrack.HIGH_TONE));
        command(thread, router, "AddToQueue", add.toByteArray());
        queue.await("HighTone queued after Tone", state -> FixtureTrack.TONE.uri.equals(state.current)
                && FixtureTrack.HIGH_TONE.uri.equals(state.next));
    }

    private static int awaitQueuedHighTone(PlayerStream<PlayerState> states, PlayerStream<QueueState> queue,
            String phase) throws Exception {
        states.await(phase, state -> state.playing(FixtureTrack.HIGH_TONE));
        queue.await("HighTone consumed from the queue", state -> FixtureTrack.HIGH_TONE.uri.equals(state.current)
                && QUEUE_DELIMITER.equals(state.next) && FixtureTrack.TONE.uri.equals(state.previous));
        return awaitTone(FixtureTrack.HIGH_TONE);
    }

    private static void verifyQueueEnd(PlayerStream<PlayerState> states, PlayerStream<QueueState> queue)
            throws Exception {
        // AudioTrack can keep counting from Tone across the transition to HighTone.
        int start = AudioDriver.playbackHeadFrames();
        if (start < 0) throw new IOException("HighTone lost its audio output before the queue ended");
        awaitAudio("three more seconds of HighTone", () -> Math.abs(AudioDriver.renderedToneHz()
                - FixtureTrack.HIGH_TONE.frequency) <= 50
                && AudioDriver.playbackHeadFrames() - start >= 30 * FRAMES_PER_TENTH_SECOND);
        states.await("queue exhaustion", state -> state.isTrack(FixtureTrack.TONE) && state.paused);
        queue.await("empty explicit queue", state -> FixtureTrack.TONE.uri.equals(state.current)
                && QUEUE_DELIMITER.equals(state.next));
        awaitStillOutput("queue exhaustion", () -> !AudioDriver.isOutputOpen() || AudioDriver.isOutputPaused());
        Log.i(TAG, "Orbit queue exhaustion verified. HighTone finished and Tone was selected paused with no queued entry");
    }

    private static void verifyRepeat(NativeTimerManagerThreadImpl thread, NativeRouter router,
            PlayerStream<PlayerState> states) throws Exception {
        command(thread, router, "Play", playRequest(FixtureTrack.TONE, FixtureTrack.HIGH_TONE));
        states.await("playback of the two-track context", state -> state.playing(FixtureTrack.TONE));
        awaitTone(FixtureTrack.TONE);
        setRepeat(thread, router, states, RepeatMode.ONE);
        PlayerState first = seek(thread, router, states, FixtureTrack.TONE, TRANSITION_SEEK_MS);
        states.await("repeat-one restarting Tone", state -> state.startedAfter(first, FixtureTrack.TONE, RepeatMode.ONE));
        int restartHead = AudioDriver.playbackHeadFrames();
        awaitAudio("audio after repeat-one", () -> {
            int head = AudioDriver.playbackHeadFrames();
            // Orbit may replace the AudioTrack at the loop boundary and reset its head to zero.
            int frames = head < restartHead ? head : head - Math.max(0, restartHead);
            return frames >= 7 * FRAMES_PER_TENTH_SECOND
                    && Math.abs(AudioDriver.renderedToneHz() - FixtureTrack.TONE.frequency) <= 50;
        });
        Log.i(TAG, "Orbit repeat-one verified. Tone restarted with a new playback ID and rendered 440 Hz again");

        setRepeat(thread, router, states, RepeatMode.ALL);
        PlayerState beforeNext = seek(thread, router, states, FixtureTrack.TONE, TRANSITION_SEEK_MS);
        states.await("repeat-all advancing to HighTone",
                state -> state.startedAfter(beforeNext, FixtureTrack.HIGH_TONE, RepeatMode.ALL));
        awaitTone(FixtureTrack.HIGH_TONE);
        PlayerState beforeWrap = seek(thread, router, states, FixtureTrack.HIGH_TONE, TRANSITION_SEEK_MS);
        states.await("repeat-all wrapping to Tone", state -> state.startedAfter(beforeWrap, FixtureTrack.TONE, RepeatMode.ALL));
        awaitTone(FixtureTrack.TONE);
        Log.i(TAG, "Orbit repeat-all verified. The context went from Tone to HighTone and wrapped to Tone");
        setRepeat(thread, router, states, RepeatMode.OFF);
    }

    private static void setRepeat(NativeTimerManagerThreadImpl thread, NativeRouter router,
            PlayerStream<PlayerState> states, RepeatMode mode) throws Exception {
        ByteArrayOutputStream options = new ByteArrayOutputStream();
        // An empty OptionalBoolean explicitly clears the flag.
        ProbeProto.bytes(options, 1, mode.track ? new byte[]{8, 1} : EMPTY);
        ProbeProto.bytes(options, 2, mode.context ? new byte[]{8, 1} : EMPTY);
        command(thread, router, "SetOptions", options.toByteArray());
        states.await("repeat mode " + mode, state -> state.hasRepeat(mode));
    }

    private static void verifyShuffle(NativeTimerManagerThreadImpl thread, NativeRouter router,
            PlayerStream<PlayerState> states) throws Exception {
        command(thread, router, "SkipNext", EMPTY);
        states.await("HighTone before shuffle", state -> state.playing(FixtureTrack.HIGH_TONE) && !state.shuffling);
        awaitTone(FixtureTrack.HIGH_TONE);
        awaitShuffleQueue(thread, router, "unshuffled HighTone", queue -> FixtureTrack.HIGH_TONE.uri.equals(queue.current)
                && QUEUE_DELIMITER.equals(queue.next) && FixtureTrack.TONE.uri.equals(queue.previous));

        setShuffle(thread, router, states, FixtureTrack.HIGH_TONE, true);
        awaitShuffleQueue(thread, router, "shuffled HighTone", queue -> FixtureTrack.HIGH_TONE.uri.equals(queue.current)
                && FixtureTrack.TONE.uri.equals(queue.next) && QUEUE_DELIMITER.equals(queue.secondNext)
                && queue.previous == null);
        PlayerState beforeShuffleAdvance = seek(thread, router, states, FixtureTrack.HIGH_TONE, TRANSITION_SEEK_MS);
        states.await("shuffle-on advance to Tone", state -> state.shuffling
                && state.startedAfter(beforeShuffleAdvance, FixtureTrack.TONE, RepeatMode.OFF));
        int tone = awaitTone(FixtureTrack.TONE);
        Log.i(TAG, "Orbit shuffle on verified. Tone moved from history to next and rendered " + tone + " Hz");

        setShuffle(thread, router, states, FixtureTrack.TONE, false);
        awaitShuffleQueue(thread, router, "restored context order", queue -> {
            String next = QUEUE_DELIMITER.equals(queue.next) ? queue.secondNext : queue.next;
            return FixtureTrack.TONE.uri.equals(queue.current) && FixtureTrack.HIGH_TONE.uri.equals(next);
        });
        PlayerState beforeOrderedAdvance = seek(thread, router, states, FixtureTrack.TONE, TRANSITION_SEEK_MS);
        states.await("shuffle-off advance to HighTone", state -> !state.shuffling
                && state.startedAfter(beforeOrderedAdvance, FixtureTrack.HIGH_TONE, RepeatMode.OFF));
        int highTone = awaitTone(FixtureTrack.HIGH_TONE);
        Log.i(TAG, "Orbit shuffle off verified. Tone preceded HighTone in the context and HighTone rendered "
                + highTone + " Hz");
    }

    private static void setShuffle(NativeTimerManagerThreadImpl thread, NativeRouter router,
            PlayerStream<PlayerState> states, FixtureTrack current, boolean enabled) throws Exception {
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        ProbeProto.number(request, 1, enabled ? 1 : 0);
        command(thread, router, "SetShufflingContext", request.toByteArray());
        states.await("shuffle " + (enabled ? "on" : "off"),
                state -> state.playing(current) && state.shuffling == enabled);
    }

    private static void awaitShuffleQueue(NativeTimerManagerThreadImpl thread, NativeRouter router,
            String phase, Predicate<QueueState> matches) throws Exception {
        try (PlayerStream<QueueState> stream = new PlayerStream<>(thread, router, "GetQueue", QueueState::read)) {
            stream.await(phase, matches);
        }
    }

    private static void verifyVolume(NativeTimerManagerThreadImpl thread, NativeRouter router) throws Exception {
        int original = AudioDriver.outputVolume();
        if (original <= 0) throw new IOException("The test track did not start at an audible volume");
        setVolume(thread, router, VOLUME_QUARTER);
        setVolume(thread, router, VOLUME_HALF);
        Log.i(TAG, "Orbit volume verified. AudioTrack accepted quarter and half gain");

        setVolume(thread, router, 0);
        int mutedHead = AudioDriver.playbackHeadFrames();
        awaitAudio("playback while muted", () -> AudioDriver.outputVolume() == 0 && mutedHead >= 0
                && AudioDriver.playbackHeadFrames() >= mutedHead + FRAMES_PER_TENTH_SECOND);
        Log.i(TAG, "Orbit mute verified. AudioTrack accepted zero gain while its playback head advanced");

        setVolume(thread, router, VOLUME_HALF);
        int unmutedHead = AudioDriver.playbackHeadFrames();
        awaitAudio("playback after unmute", () -> unmutedHead >= 0
                && AudioDriver.playbackHeadFrames() >= unmutedHead + FRAMES_PER_TENTH_SECOND);
        awaitTone(FixtureTrack.HIGH_TONE);
        Log.i(TAG, "Orbit unmute verified. HighTone continued at the previous half gain");
        if (original != VOLUME_HALF) setVolume(thread, router, original);
    }

    private static void setVolume(NativeTimerManagerThreadImpl thread, NativeRouter router, int volume)
            throws Exception {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        ProbeProto.number(payload, 1, volume);
        long status = ProbeProto.numberOrZero(send(thread, router, VOLUME + "VolumeSet", payload.toByteArray()), 1);
        if (status != 0) throw new IOException("Orbit VolumeSet returned status " + status);
        awaitAudio("AudioTrack gain " + volume, () -> AudioDriver.outputVolume() == volume);
    }

    private static int awaitTone(FixtureTrack track) throws Exception {
        awaitAudio(track.title + " PCM", () -> Math.abs(AudioDriver.renderedToneHz() - track.frequency) <= 50);
        return AudioDriver.renderedToneHz();
    }

    private static PlayerState seek(NativeTimerManagerThreadImpl thread, NativeRouter router,
            PlayerStream<PlayerState> states, FixtureTrack track, int targetMs) throws Exception {
        MediaCodecFileDecompressor.resetSeekObservation();
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        ProbeProto.number(request, 3, targetMs);
        command(thread, router, "SeekTo", request.toByteArray());
        String phase = "seek to " + targetMs + " ms";
        PlayerState state = states.await(phase, event -> event.playing(track) && event.positionMs >= 0
                && Math.abs(event.positionMs - targetMs) <= 150);
        awaitAudio(phase + " in the decoder", () -> {
            long sampleUs = MediaCodecFileDecompressor.lastSeekSampleUs();
            return sampleUs >= 0 && Math.abs(sampleUs - TimeUnit.MILLISECONDS.toMicros(targetMs)) <= 55_000;
        });
        return state;
    }

    private static int awaitStillOutput(String phase, BooleanSupplier quiet) throws Exception {
        // Frames already handed to Android can finish after the driver reports a state change.
        long stableSince = System.nanoTime();
        long deadline = stableSince + TimeUnit.SECONDS.toNanos(6);
        int lastFrame = AudioDriver.playbackHeadFrames();
        while (System.nanoTime() < deadline) {
            int frame = AudioDriver.playbackHeadFrames();
            if (!quiet.getAsBoolean() || frame != lastFrame) {
                stableSince = System.nanoTime();
                lastFrame = frame;
            } else if (System.nanoTime() - stableSince >= TimeUnit.MILLISECONDS.toNanos(250)) {
                return frame;
            }
            Thread.sleep(20);
        }
        throw new IOException("Android audio output did not settle after " + phase);
    }

    private static void awaitAudio(String phase, BooleanSupplier ready) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (!ready.getAsBoolean()) {
            if (System.nanoTime() >= deadline) {
                throw new IOException("Android audio output did not confirm " + phase);
            }
            Thread.sleep(20);
        }
    }

    private static void command(NativeTimerManagerThreadImpl thread, NativeRouter router, String method, byte[] payload)
            throws Exception {
        byte[] response = send(thread, router, PLAYER + method, payload);
        long error = ProbeProto.numberOrZero(response, 1);
        if (error != 0) throw new IOException("Orbit " + method + " returned player error " + error);
    }

    private interface DecodeEvent<T> {
        T read(byte[] message) throws IOException;
    }

    private static final class PlayerStream<T> implements AutoCloseable, ResolveCallback {
        private final NativeTimerManagerThreadImpl thread;
        private final NativeLifetime lifetime;
        private final LinkedBlockingQueue<Object> replies = new LinkedBlockingQueue<>();

        private final String method;
        private final DecodeEvent<T> decode;

        PlayerStream(NativeTimerManagerThreadImpl thread, NativeRouter router, String method, DecodeEvent<T> decode)
                throws Exception {
            this.thread = thread;
            this.method = method;
            this.decode = decode;
            lifetime = (NativeLifetime) Objects.requireNonNull(onCore(thread,
                    () -> router.resolve(new Request("SUB", PLAYER + method, EMPTY), this)),
                    "Orbit did not subscribe to " + method);
        }

        @Override public void onError(Throwable error) { replies.add(error); }
        @Override public void onResolved(Response response) { replies.add(response); }

        T await(String phase, Predicate<T> matches) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            for (long remaining = deadline - System.nanoTime(); remaining > 0;
                    remaining = deadline - System.nanoTime()) {
                Object reply = replies.poll(remaining, TimeUnit.NANOSECONDS);
                if (reply == null) break;
                if (reply instanceof Throwable) throw new IOException("Orbit player state failed", (Throwable) reply);
                Response response = (Response) reply;
                if (response.status != 200) throw new IOException("Orbit " + method + " returned " + response.status);
                T state = decode.read(response.body == null ? EMPTY : response.body);
                if (state != null && matches.test(state)) return state;
            }
            throw new IOException("Orbit player state did not confirm " + phase);
        }

        @Override public void close() throws Exception { runOnCore(thread, lifetime::destroy); }
    }

    private static final class PlayerState {
        final String track;
        final long positionMs;
        final boolean playing;
        final boolean paused;
        final byte[] playbackId;
        final boolean shuffling;
        final boolean repeatingTrack;
        final boolean repeatingContext;

        private PlayerState(String track, long positionMs, boolean playing, boolean paused, byte[] playbackId,
                boolean shuffling, boolean repeatingTrack, boolean repeatingContext) {
            this.track = track;
            this.positionMs = positionMs;
            this.playing = playing;
            this.paused = paused;
            this.playbackId = playbackId;
            this.shuffling = shuffling;
            this.repeatingTrack = repeatingTrack;
            this.repeatingContext = repeatingContext;
        }

        boolean isTrack(FixtureTrack expected) { return expected.uri.equals(track); }

        boolean playing(FixtureTrack expected) { return isTrack(expected) && playing && !paused; }

        boolean hasRepeat(RepeatMode mode) {
            return repeatingTrack == mode.track && repeatingContext == mode.context;
        }

        boolean startedAfter(PlayerState previous, FixtureTrack expected, RepeatMode mode) {
            return playing(expected) && hasRepeat(mode) && positionMs >= 0 && positionMs <= 500
                    && playbackId != null && previous.playbackId != null && !Arrays.equals(playbackId, previous.playbackId);
        }

        static PlayerState read(byte[] message) throws IOException {
            String track = trackAt(message, 7);
            if (track == null) return null;
            byte[] position = ProbeProto.optionalBytes(message, 11);
            byte[] options = ProbeProto.optionalBytes(message, 17);
            if (options == null) options = EMPTY;
            return new PlayerState(track, position == null ? -1 : ProbeProto.numberOrZero(position, 1),
                    ProbeProto.numberOrZero(message, 13) != 0, ProbeProto.numberOrZero(message, 14) != 0,
                    ProbeProto.optionalBytes(message, 8), ProbeProto.numberOrZero(options, 1) != 0,
                    ProbeProto.numberOrZero(options, 3) != 0,
                    ProbeProto.numberOrZero(options, 2) != 0);
        }
    }

    private static final class QueueState {
        final String current;
        final String next;
        final String previous;
        final String secondNext;

        private QueueState(String current, String next, String previous, String secondNext) {
            this.current = current;
            this.next = next;
            this.previous = previous;
            this.secondNext = secondNext;
        }

        static QueueState read(byte[] message) throws IOException {
            return new QueueState(trackAt(message, 2), trackAt(message, 3), trackAt(message, 4), trackAt(message, 3, 1));
        }
    }

    private static String trackAt(byte[] message, int field) throws IOException {
        return trackAt(message, field, 0);
    }

    private static String trackAt(byte[] message, int field, int occurrence) throws IOException {
        byte[] provided = ProbeProto.optionalBytes(message, field, occurrence);
        if (provided == null) return null;
        byte[] context = ProbeProto.optionalBytes(provided, 1);
        if (context == null) return null;
        byte[] uri = ProbeProto.optionalBytes(context, 1);
        return uri == null ? null : new String(uri, StandardCharsets.UTF_8);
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

    private static byte[] contextTrack(FixtureTrack track) {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        string(message, 1, track.uri);
        return message.toByteArray();
    }

    private static byte[] playRequest(FixtureTrack... tracks) {
        ByteArrayOutputStream page = new ByteArrayOutputStream();
        for (FixtureTrack track : tracks) ProbeProto.bytes(page, 1, contextTrack(track));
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
        private final File workspace;

        LocalReader(File workspace) { this.workspace = workspace; }

        public byte[] runQuery() {
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            for (FixtureTrack track : FixtureTrack.values()) {
                ByteArrayOutputStream metadata = new ByteArrayOutputStream();
                string(metadata, 1, track.title);
                string(metadata, 2, ALBUM);
                string(metadata, 3, ARTIST);
                ProbeProto.number(metadata, 4, DURATION);
                ByteArrayOutputStream file = new ByteArrayOutputStream();
                string(file, 1, new File(workspace, track.asset).getPath());
                ProbeProto.bytes(file, 2, metadata.toByteArray());
                ProbeProto.bytes(result, 1, file.toByteArray());
            }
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
