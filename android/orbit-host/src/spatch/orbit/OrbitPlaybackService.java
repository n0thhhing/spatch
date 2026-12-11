package spatch.orbit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class OrbitPlaybackService extends Service {
    private static final String TAG = "SpatchOrbit";
    private static final String CHANNEL_ID = "orbit_playback";
    private static final String PREFS_HOST = "orbit_host";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final int NOTIFICATION_ID = 1001;

    static final String ACTION_BOOT = "spatch.orbit.action.BOOT";
    static final String ACTION_SHUTDOWN = "spatch.orbit.action.SHUTDOWN";
    static final String ACTION_SIGN_OUT = "spatch.orbit.action.SIGN_OUT";
    static final String ACTION_PLAY_PAUSE = "spatch.orbit.action.PLAY_PAUSE";
    static final String ACTION_PLAY = "spatch.orbit.action.PLAY";
    static final String ACTION_PAUSE = "spatch.orbit.action.PAUSE";
    static final String ACTION_NEXT = "spatch.orbit.action.NEXT";
    static final String ACTION_PREVIOUS = "spatch.orbit.action.PREVIOUS";

    static final String EXTRA_DEVICE_ID = "deviceId";
    static final String EXTRA_PLAY_URI = "play";
    static final String EXTRA_UI = "ui";

    private static final int CMD_PAUSE = 0;
    private static final int CMD_RESUME = 1;
    private static final int CMD_PREVIOUS = 2;
    private static final int CMD_NEXT = 3;
    private static final int CMD_SEEK = 4;
    private static final int CMD_PLAY_URI = 7;

    interface BootListener {
        void onBootUpdate(boolean ready, boolean uiMode, boolean needsSignIn, String message, Throwable error);
    }

    private static final CopyOnWriteArrayList<BootListener> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile boolean booted;
    private static volatile boolean booting;
    private static volatile boolean needsSignIn;
    private static volatile boolean uiMode;
    private static volatile boolean bridgeConnected;
    private static volatile String lastMessage;
    private static volatile Throwable lastError;
    private static volatile OrbitPlaybackService activeService;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bootExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService artExecutor = Executors.newSingleThreadExecutor();

    private NotificationManager notificationManager;
    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private MediaSession mediaSession;
    private boolean inForeground;
    private boolean hasAudioFocus;
    private boolean focusRequested;
    private boolean resumeOnFocusGain;
    private boolean noisyReceiverRegistered;

    private final AudioManager.OnAudioFocusChangeListener audioFocusListener = this::onAudioFocusChange;
    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                onBecomingNoisy();
            }
        }
    };

    private long seenRevision = -1L;
    private String trackUri = "";
    private String title = "";
    private String artist = "";
    private String album = "";
    private String imageUrl = "";
    private boolean playing;
    private boolean buffering;
    private boolean canNext = true;
    private boolean canPrevious = true;
    private long positionMs;
    private long durationMs;
    private String artUrl = "";
    private Bitmap artBitmap;
    private boolean syncPending;

    static boolean isBooted() { return booted; }
    static boolean isBooting() { return booting; }
    static boolean needsSignIn() { return needsSignIn; }
    static boolean isUiMode() { return uiMode; }
    static String lastMessage() { return lastMessage; }
    static Throwable lastError() { return lastError; }
    static AuthProbe.PendingLogin pendingLogin() { return AuthProbe.currentPendingLogin(); }

    static void addBootListener(BootListener listener) {
        if (listener != null) LISTENERS.addIfAbsent(listener);
    }

    static void removeBootListener(BootListener listener) {
        if (listener != null) LISTENERS.remove(listener);
    }

    static String savedDeviceId(Context context) {
        return context.getSharedPreferences(PREFS_HOST, MODE_PRIVATE).getString(KEY_DEVICE_ID, null);
    }

    static void startBoot(Context context, String deviceId, String playUri, boolean ui) {
        if (deviceId != null && !deviceId.isEmpty()) {
            context.getSharedPreferences(PREFS_HOST, MODE_PRIVATE).edit().putString(KEY_DEVICE_ID, deviceId).apply();
        }
        Intent intent = new Intent(context, OrbitPlaybackService.class);
        intent.setAction(ACTION_BOOT);
        if (deviceId != null) intent.putExtra(EXTRA_DEVICE_ID, deviceId);
        if (playUri != null) intent.putExtra(EXTRA_PLAY_URI, playUri);
        intent.putExtra(EXTRA_UI, ui);
        context.startForegroundService(intent);
    }

    static void shutdown(Context context) {
        Intent intent = new Intent(context, OrbitPlaybackService.class);
        intent.setAction(ACTION_SHUTDOWN);
        context.startService(intent);
    }

    static void signOut(Context context) {
        Intent intent = new Intent(context, OrbitPlaybackService.class);
        intent.setAction(ACTION_SIGN_OUT);
        context.startService(intent);
    }

    static void completeSignIn(String username, byte[] authBlob, String accessToken) {
        OrbitPlaybackService service = activeService;
        if (service != null) {
            service.bootExecutor.execute(() -> service.runCompleteSignIn(username, authBlob, accessToken));
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        activeService = this;
        notificationManager = getSystemService(NotificationManager.class);
        audioManager = getSystemService(AudioManager.class);
        initAudioFocus();
        ensureChannel();
        initMediaSession();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_SHUTDOWN.equals(action)) {
            bootExecutor.execute(() -> runShutdown(true, false));
            return START_NOT_STICKY;
        }
        if (ACTION_SIGN_OUT.equals(action)) {
            bootExecutor.execute(() -> runShutdown(true, true));
            return START_NOT_STICKY;
        }
        if (ACTION_PLAY_PAUSE.equals(action)) {
            dispatchCommand(playing ? CMD_PAUSE : CMD_RESUME, 0L, "");
            return START_NOT_STICKY;
        }
        if (ACTION_PLAY.equals(action)) {
            dispatchCommand(CMD_RESUME, 0L, "");
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE.equals(action)) {
            dispatchCommand(CMD_PAUSE, 0L, "");
            return START_NOT_STICKY;
        }
        if (ACTION_NEXT.equals(action)) {
            dispatchCommand(CMD_NEXT, 0L, "");
            return START_NOT_STICKY;
        }
        if (ACTION_PREVIOUS.equals(action)) {
            dispatchCommand(CMD_PREVIOUS, 1L, "");
            return START_NOT_STICKY;
        }

        // startForegroundService() requires promoting within the FGS timeout window before boot completes.
        promoteForeground(buildNotification());

        if (ACTION_BOOT.equals(action) && intent != null) {
            String deviceId = intent.getStringExtra(EXTRA_DEVICE_ID);
            String playUri = intent.getStringExtra(EXTRA_PLAY_URI);
            boolean wantUi = intent.getBooleanExtra(EXTRA_UI, false);
            if (wantUi) uiMode = true;
            bootExecutor.execute(() -> runBoot(deviceId, playUri, wantUi));
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Keep the foreground service alive when OrbitActivity is swiped from recents while playback is active.
        if (!booted && !playing) {
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        if (activeService == this) activeService = null;
        spatch.SpatchUi.setMediaListener(null);
        unregisterNoisyReceiver();
        abandonAudioFocus();
        if (mediaSession != null) {
            mediaSession.setActive(false);
            mediaSession.release();
            mediaSession = null;
        }
        if (AuthProbe.currentCore() != null || AuthProbe.currentPendingLogin() != null) {
            bridgeConnected = false;
            booted = false;
            needsSignIn = false;
            uiMode = false;
            // Core teardown blocks on the native timer thread, so run it off the main thread.
            new Thread(AuthProbe::shutdown, "Orbit teardown").start();
        }
        bootExecutor.shutdown();
        artExecutor.shutdownNow();
        super.onDestroy();
    }

    private void ensureChannel() {
        if (notificationManager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Background audio playback controls");
        channel.setShowBadge(false);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        notificationManager.createNotificationChannel(channel);
    }

    private void initMediaSession() {
        mediaSession = new MediaSession(this, "SpatchOrbit");
        mediaSession.setSessionActivity(contentIntent());
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() {
                dispatchCommand(CMD_RESUME, 0L, "");
            }

            @Override public void onPause() {
                dispatchCommand(CMD_PAUSE, 0L, "");
            }

            @Override public void onSkipToNext() {
                dispatchCommand(CMD_NEXT, 0L, "");
            }

            @Override public void onSkipToPrevious() {
                dispatchCommand(CMD_PREVIOUS, 1L, "");
            }

            @Override public void onSeekTo(long pos) {
                dispatchCommand(CMD_SEEK, Math.max(0L, pos), "");
            }

            @Override public void onStop() {
                dispatchCommand(CMD_PAUSE, 0L, "");
            }

            @Override public void onPlayFromMediaId(String mediaId, Bundle extras) {
                if (mediaId != null && mediaId.startsWith("spotify:")) {
                    dispatchCommand(CMD_PLAY_URI, 0L, mediaId);
                }
            }
        }, mainHandler);
        updateMediaSession();
        mediaSession.setActive(true);
    }

    private void dispatchCommand(int action, long value, String target) {
        if (!bridgeConnected) return;
        if (action == CMD_RESUME || action == CMD_PLAY_URI) {
            resumeOnFocusGain = false;
            if (!requestAudioFocus()) return;
        } else if (action == CMD_PAUSE) {
            resumeOnFocusGain = false;
            unregisterNoisyReceiver();
            abandonAudioFocus();
        }
        spatch.SpatchUi.sendPlayerCommand(action, value, target == null ? "" : target);
    }

    private void sendPauseCommand() {
        if (!bridgeConnected) return;
        spatch.SpatchUi.sendPlayerCommand(CMD_PAUSE, 0L, "");
    }

    private void initAudioFocus() {
        if (audioManager == null) return;
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(audioFocusListener, mainHandler)
                .build();
    }

    private boolean requestAudioFocus() {
        if (audioManager == null || audioFocusRequest == null) return true;
        if (hasAudioFocus) return true;
        int result = audioManager.requestAudioFocus(audioFocusRequest);
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            hasAudioFocus = true;
            focusRequested = true;
            return true;
        }
        hasAudioFocus = false;
        Log.w(TAG, "Audio focus request denied: " + result);
        return false;
    }

    private void abandonAudioFocus() {
        resumeOnFocusGain = false;
        hasAudioFocus = false;
        if (audioManager != null && audioFocusRequest != null && focusRequested) {
            audioManager.abandonAudioFocusRequest(audioFocusRequest);
            focusRequested = false;
        }
    }

    private void onAudioFocusChange(int focusChange) {
        switch (focusChange) {
            case AudioManager.AUDIOFOCUS_GAIN:
                hasAudioFocus = true;
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false;
                    if (bridgeConnected) {
                        spatch.SpatchUi.sendPlayerCommand(CMD_RESUME, 0L, "");
                    }
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS:
                abandonAudioFocus();
                unregisterNoisyReceiver();
                if (playing) {
                    sendPauseCommand();
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                // Pause instead of ducking because Orbit renders directly through Oboe without an app-level gain control.
                hasAudioFocus = false;
                unregisterNoisyReceiver();
                if (playing) {
                    resumeOnFocusGain = true;
                    sendPauseCommand();
                }
                break;
            default:
                break;
        }
    }

    private void registerNoisyReceiver() {
        if (noisyReceiverRegistered) return;
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        noisyReceiverRegistered = true;
    }

    private void unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return;
        noisyReceiverRegistered = false;
        try {
            unregisterReceiver(noisyReceiver);
        } catch (IllegalArgumentException ignored) {
        }
    }

    private void onBecomingNoisy() {
        Log.i(TAG, "Audio becoming noisy; pausing playback");
        unregisterNoisyReceiver();
        abandonAudioFocus();
        if (playing) {
            sendPauseCommand();
        }
    }

    private void runBoot(String deviceId, String playUri, boolean wantUi) {
        booting = true;
        needsSignIn = false;
        lastError = null;
        try {
            AuthProbe.LiveCore core = AuthProbe.currentCore();
            String result;
            if (core == null) {
                System.loadLibrary("orbit-jni-spotify");
                Log.i(TAG, "Orbit JNI loaded in service");
                String effectiveDeviceId = (deviceId != null && !deviceId.isEmpty()) ? deviceId : savedDeviceId(this);
                AuthProbe.BootResult bootResult = AuthProbe.boot(getApplicationContext(), effectiveDeviceId);
                core = bootResult.core;
                result = bootResult.message;
                if (bootResult.needsSignIn()) {
                    needsSignIn = true;
                    lastMessage = result;
                    booting = false;
                    notifyListeners(false, uiMode, true, result, null);
                    mainHandler.post(this::demoteForSignIn);
                    return;
                }
                if (core == null) {
                    lastMessage = result;
                    booting = false;
                    notifyListeners(false, uiMode, false, result, null);
                    mainHandler.post(this::demoteIfIdle);
                    return;
                }
                getSharedPreferences(PREFS_HOST, MODE_PRIVATE).edit().putString(KEY_DEVICE_ID, core.deviceId).apply();
                booted = true;
            } else {
                result = core.summary + " (reattached)";
            }

            ensurePlayerBridge();

            if (playUri != null && !playUri.isEmpty()) {
                String playResult = PlayProbe.play(core.transport, playUri);
                result = result + "\n" + playResult;
            }
            if (wantUi || uiMode) {
                result = result + "\nSpatch UI connected";
            }

            lastMessage = result;
            booting = false;
            Log.i(TAG, "Orbit service ready. " + result);
            notifyListeners(true, uiMode, false, result, null);
            scheduleSync();
        } catch (Throwable error) {
            booting = false;
            lastError = error;
            Log.e(TAG, "Orbit service boot failed", error);
            notifyListeners(booted, uiMode, false, null, error);
            mainHandler.post(this::demoteIfIdle);
        }
    }

    private void runCompleteSignIn(String username, byte[] authBlob, String accessToken) {
        booting = true;
        needsSignIn = false;
        lastError = null;
        try {
            AuthProbe.BootResult bootResult = AuthProbe.completeLogin(getApplicationContext(), username, authBlob, accessToken);
            if (bootResult.core == null) {
                booting = false;
                lastMessage = bootResult.message;
                notifyListeners(false, uiMode, false, bootResult.message, null);
                return;
            }
            getSharedPreferences(PREFS_HOST, MODE_PRIVATE).edit().putString(KEY_DEVICE_ID, bootResult.core.deviceId).apply();
            booted = true;
            uiMode = true;
            ensurePlayerBridge();
            lastMessage = bootResult.message + "\nSpatch UI connected";
            booting = false;
            Log.i(TAG, "Orbit service ready after sign-in. " + lastMessage);
            notifyListeners(true, true, false, lastMessage, null);
            scheduleSync();
        } catch (Throwable error) {
            booting = false;
            lastError = error;
            Log.e(TAG, "Orbit post-login boot failed", error);
            notifyListeners(false, uiMode, AuthProbe.currentPendingLogin() != null, null, error);
        }
    }

    private void runShutdown(boolean stopService, boolean signOut) {
        spatch.SpatchUi.setMediaListener(null);
        bridgeConnected = false;
        booted = false;
        booting = false;
        needsSignIn = false;
        uiMode = false;
        lastError = null;
        mainHandler.post(() -> {
            resetMediaState();
            if (inForeground) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                inForeground = false;
            }
            if (notificationManager != null) {
                notificationManager.cancel(NOTIFICATION_ID);
            }
        });
        if (signOut) AuthProbe.signOut();
        else AuthProbe.shutdown();
        lastMessage = signOut ? "Signed out" : "Orbit core shut down";
        notifyListeners(false, false, false, lastMessage, null);
        if (stopService) {
            mainHandler.post(this::stopSelf);
        }
    }

    private void resetMediaState() {
        unregisterNoisyReceiver();
        abandonAudioFocus();
        seenRevision = -1L;
        trackUri = "";
        title = "";
        artist = "";
        album = "";
        imageUrl = "";
        playing = false;
        buffering = false;
        positionMs = 0L;
        durationMs = 0L;
        artUrl = "";
        artBitmap = null;
        if (mediaSession != null) {
            mediaSession.setPlaybackState(new PlaybackState.Builder()
                    .setState(PlaybackState.STATE_STOPPED, 0L, 0.0f, SystemClock.elapsedRealtime())
                    .build());
            mediaSession.setActive(false);
        }
    }

    private void ensurePlayerBridge() {
        if (!spatch.SpatchApp.load(getApplicationContext())) {
            throw new IllegalStateException("Failed to load Spatch Rust core library");
        }
        spatch.SpatchUi.attachNative();
        spatch.SpatchUi.setMediaListener(this::scheduleSync);
        spatch.SpatchUi.connectPlayer();
        bridgeConnected = true;
    }

    private void notifyListeners(boolean ready, boolean ui, boolean signInRequired, String message, Throwable error) {
        mainHandler.post(() -> {
            for (BootListener listener : LISTENERS) {
                listener.onBootUpdate(ready, ui, signInRequired, message, error);
            }
        });
    }

    private void scheduleSync() {
        synchronized (this) {
            if (syncPending) return;
            syncPending = true;
        }
        mainHandler.post(this::syncPlayerState);
    }

    private void syncPlayerState() {
        synchronized (this) {
            syncPending = false;
        }
        if (!bridgeConnected) return;
        String[] state = spatch.SpatchUi.playerState(seenRevision);
        if (state == null || state.length < 18) return;

        boolean wasPlaying = playing;
        seenRevision = parseLong(state[0], seenRevision);
        trackUri = safe(state[1]);
        title = safe(state[2]);
        artist = safe(state[3]);
        album = safe(state[4]);
        String nextImageUrl = safe(state[5]);
        playing = "true".equals(state[6]);
        positionMs = parseLong(state[9], 0L);
        durationMs = parseLong(state[10], 0L);
        buffering = "true".equals(state[15]);
        canNext = !"false".equals(state[16]);
        canPrevious = !"false".equals(state[17]);

        if (playing && !wasPlaying) {
            resumeOnFocusGain = false;
            if (requestAudioFocus()) {
                registerNoisyReceiver();
            } else {
                sendPauseCommand();
            }
        } else if (!playing && wasPlaying) {
            unregisterNoisyReceiver();
            if (!resumeOnFocusGain) {
                abandonAudioFocus();
            }
        }

        if (!nextImageUrl.equals(imageUrl)) {
            imageUrl = nextImageUrl;
            if (imageUrl.isEmpty()) {
                artUrl = "";
                artBitmap = null;
            } else if (!imageUrl.equals(artUrl)) {
                fetchAlbumArt(imageUrl);
            }
        }

        updateMediaSession();
        updateNotification();
    }

    private void fetchAlbumArt(String url) {
        artExecutor.execute(() -> {
            Bitmap decoded = downloadBitmap(url);
            if (decoded == null) return;
            mainHandler.post(() -> {
                if (!url.equals(imageUrl)) return;
                artUrl = url;
                artBitmap = decoded;
                updateMediaSession();
                updateNotification();
            });
        });
    }

    private static Bitmap downloadBitmap(String urlString) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlString).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setInstanceFollowRedirects(true);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            try (InputStream in = conn.getInputStream()) {
                return BitmapFactory.decodeStream(in);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void updateMediaSession() {
        if (mediaSession == null) return;

        int playbackState;
        if (playing && buffering) {
            playbackState = PlaybackState.STATE_BUFFERING;
        } else if (playing) {
            playbackState = PlaybackState.STATE_PLAYING;
        } else if (!trackUri.isEmpty() || !title.isEmpty()) {
            playbackState = PlaybackState.STATE_PAUSED;
        } else {
            playbackState = PlaybackState.STATE_NONE;
        }

        long actions = PlaybackState.ACTION_PLAY
                | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_STOP
                | PlaybackState.ACTION_SEEK_TO;
        if (canNext) actions |= PlaybackState.ACTION_SKIP_TO_NEXT;
        if (canPrevious) actions |= PlaybackState.ACTION_SKIP_TO_PREVIOUS;

        float speed = (playing && !buffering) ? 1.0f : 0.0f;
        PlaybackState state = new PlaybackState.Builder()
                .setActions(actions)
                .setState(playbackState, positionMs, speed, SystemClock.elapsedRealtime())
                .build();
        mediaSession.setPlaybackState(state);

        if (!title.isEmpty() || !trackUri.isEmpty()) {
            MediaMetadata.Builder meta = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, trackUri)
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, Math.max(0L, durationMs));
            if (!imageUrl.isEmpty()) {
                meta.putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, imageUrl);
            }
            if (artBitmap != null && imageUrl.equals(artUrl)) {
                meta.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artBitmap);
            }
            mediaSession.setMetadata(meta.build());
        }
        if (!mediaSession.isActive()) {
            mediaSession.setActive(true);
        }
    }

    private void updateNotification() {
        Notification notification = buildNotification();
        if (playing) {
            promoteForeground(notification);
        } else {
            if (inForeground && !booting) {
                stopForeground(STOP_FOREGROUND_DETACH);
                inForeground = false;
            }
            if (notificationManager != null) {
                notificationManager.notify(NOTIFICATION_ID, notification);
            }
        }
    }

    private void promoteForeground(Notification notification) {
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        inForeground = true;
    }

    private void demoteForSignIn() {
        if (inForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            inForeground = false;
        }
    }

    private void demoteIfIdle() {
        if (!booted && !needsSignIn && !playing && inForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            inForeground = false;
            stopSelf();
        }
    }

    private Notification buildNotification() {
        String contentTitle = !title.isEmpty() ? title : (booted ? "Spatch Orbit" : "Starting Spatch Orbit…");
        String contentText = !artist.isEmpty() ? artist : (booted ? "Ready for playback" : "Connecting to Spotify core");

        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(playing ? android.R.drawable.ic_media_play : android.R.drawable.ic_media_pause)
                .setContentTitle(contentTitle)
                .setContentText(contentText)
                .setContentIntent(contentIntent())
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(playing)
                .setOnlyAlertOnce(true)
                .addAction(action(android.R.drawable.ic_media_previous, "Previous", ACTION_PREVIOUS, 1))
                .addAction(action(
                        playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing ? "Pause" : "Play",
                        ACTION_PLAY_PAUSE,
                        2))
                .addAction(action(android.R.drawable.ic_media_next, "Next", ACTION_NEXT, 3));

        if (!album.isEmpty()) {
            builder.setSubText(album);
        }
        if (artBitmap != null && imageUrl.equals(artUrl)) {
            builder.setLargeIcon(artBitmap);
        }
        if (mediaSession != null) {
            builder.setStyle(new Notification.MediaStyle()
                    .setMediaSession(mediaSession.getSessionToken())
                    .setShowActionsInCompactView(0, 1, 2));
        }
        return builder.build();
    }

    private Notification.Action action(int icon, String label, String actionName, int requestCode) {
        Intent intent = new Intent(this, OrbitPlaybackService.class).setAction(actionName);
        PendingIntent pending = PendingIntent.getService(
                this, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, icon), label, pending).build();
    }

    private PendingIntent contentIntent() {
        Intent intent = new Intent(this, OrbitActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static long parseLong(String value, long fallback) {
        if (value == null || value.isEmpty()) return fallback;
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
