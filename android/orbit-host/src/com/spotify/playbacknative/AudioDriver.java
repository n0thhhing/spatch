package com.spotify.playbacknative;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.Log;
import java.nio.ByteBuffer;

// The core's Java audio sink: it opens this driver, pushes decoded PCM through write() and drives play/pause/flush.
// Ported from Spotify's AudioDriver with the same buffering, end-of-stream and underrun bookkeeping; Spotify's
// listener, ducking and audio-route plumbing are left out. The core also flags sUsingOboe when it renders through
// Oboe itself instead, and reads the focus callbacks (null means focus is treated as granted).
public final class AudioDriver implements AudioTrack.OnPlaybackPositionUpdateListener {
    private static final String TAG = "SpatchOrbit";
    private static final int CORE_SAMPLE_FORMAT_16_BITS_PER_SAMPLE = 16;
    private static final int CORE_SAMPLE_FORMAT_IEEE_FLOAT = 17;
    private static final int MINIMUM_FRAMES_BEFORE_PLAY = 512;
    private static final int SPOTIFY_MAX_VOLUME = 65535;

    public static volatile boolean sUsingOboe;
    private long nThis;

    private final Object mutex = new Object();
    private final FloatPcmSupportDeviceSet floatPcm;
    private AudioTrack track;
    private HandlerThread handlerThread;
    private Handler handler;
    // Bytes per sample: 2 for 16-bit PCM, 4 for float; these equal AudioFormat.ENCODING_PCM_16BIT / _FLOAT.
    private int sampleFormat = 2;
    private int sampleRate;
    private int channelConfig;
    private int bytesPerFrame;
    private int bufferSizeInBytes;
    private boolean open;
    private boolean createFailed;
    private boolean paused = true;
    private boolean playing;
    private boolean inUnderrun;
    private boolean trackHasEnded;
    private boolean trackEndReached;
    private boolean stopPlaybackAtEndOfStream;
    private int framesBufferedBeforePlay;
    private int markerFallbackPosition;
    private int sdkUnderrunCount;
    private int ignoreUnderruns;
    private int ignoreUnderrunsForFrames;
    private int ignoreUnderrunsAfterEndOfStreamMs;

    public interface AudioDriverCallbacks {
        boolean requestAudioFocus(AudioFeatures features);

        void abandonAudioFocus();

        boolean maybeAbandonAudioFocus();
    }

    public AudioDriver(Context context) {
        floatPcm = context == null ? null : new FloatPcmSupportDeviceSet(context);
    }

    public AudioDriverCallbacks getAudioDriverCallbacks() { return null; }

    public native void onBufferUnderrun(int frames);

    public native void onDestroy();

    public native void onFlush();

    /** Returns the sample format actually used: float only when the device set allows it, else 16-bit. */
    public int open(int sampleRate, int channels, int coreSampleFormat, int streamType, int contentType) {
        if (coreSampleFormat != CORE_SAMPLE_FORMAT_16_BITS_PER_SAMPLE && coreSampleFormat != CORE_SAMPLE_FORMAT_IEEE_FLOAT) {
            Log.w(TAG, "audio: unsupported sample format " + coreSampleFormat);
            return 0;
        }
        boolean useFloat = coreSampleFormat == CORE_SAMPLE_FORMAT_IEEE_FLOAT && floatPcm != null && floatPcm.isFloatPcmSupported();
        sampleFormat = useFloat ? 4 : 2;
        open(sampleRate, channels, streamType, contentType);
        return useFloat ? CORE_SAMPLE_FORMAT_IEEE_FLOAT : CORE_SAMPLE_FORMAT_16_BITS_PER_SAMPLE;
    }

    public void open(int sampleRate, int channels, int streamType, int contentType) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        this.sampleRate = sampleRate;
        channelConfig = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        bytesPerFrame = channels * sampleFormat;
        // One second of audio, or the platform minimum if that is larger.
        bufferSizeInBytes = Math.max(bytesPerFrame * sampleRate, AudioTrack.getMinBufferSize(sampleRate, channelConfig, sampleFormat));
        if (handlerThread == null) {
            handlerThread = new HandlerThread("AudioDriverHandlerThread");
            handlerThread.start();
            handler = new Handler(handlerThread.getLooper());
        }
        open = true;
        createAudioTrack();
        Log.i(TAG, "audio: open " + sampleRate + " Hz, " + channels + " ch, " + (sampleFormat == 4 ? "float" : "16-bit"));
        if (track != null) {
            synchronized (mutex) {
                track.setNotificationMarkerPosition(0);
                markerFallbackPosition = 0;
                sdkUnderrunCount = 0;
            }
        }
    }

    public void open(int sampleRate, int channels, int streamType) { open(sampleRate, channels, streamType, 0); }

    public void open(int sampleRate, int channels) { open(sampleRate, channels, 0); }

    public int write(byte[] data, int length) {
        if (track == null) return 0;
        checkUnderrun();
        boolean ended;
        boolean endReached;
        boolean isPlaying;
        synchronized (mutex) {
            ended = trackHasEnded;
            endReached = trackEndReached;
            isPlaying = playing;
        }
        if (stopPlaybackAtEndOfStream && ended) {
            if (!endReached) {
                if (!isPlaying) maybeStartPlayback(true);
                return -1;
            }
            stopPlaybackAtTrackEnd();
        }
        int written = track.write(ByteBuffer.wrap(data), length, AudioTrack.WRITE_BLOCKING);
        if (written <= 0) return 0;
        synchronized (mutex) {
            if (!stopPlaybackAtEndOfStream || trackEndReached) {
                trackEndReached = false;
                trackHasEnded = false;
            }
            int frames = written / bytesPerFrame;
            track.setNotificationMarkerPosition(track.getNotificationMarkerPosition() + frames);
            markerFallbackPosition += frames;
            if (ignoreUnderruns > 0) {
                if (ignoreUnderrunsForFrames <= 0) {
                    ignoreUnderruns = 0;
                    ignoreUnderrunsForFrames = 0;
                } else {
                    ignoreUnderrunsForFrames -= written;
                }
            }
            if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) framesBufferedBeforePlay += frames;
        }
        maybeStartPlayback(false);
        return written;
    }

    public void startPlayback() {
        synchronized (mutex) {
            playing = true;
            if (trackHasEnded) {
                getAndResetUnderrunCount();
                trackHasEnded = false;
                trackEndReached = false;
                ignoreUnderruns = 0;
                ignoreUnderrunsForFrames = 0;
            }
            inUnderrun = false;
        }
        maybeStartPlayback(false);
    }

    public void stopPlayback() {
        if (track != null) track.pause();
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
        Log.i(TAG, "audio: paused=" + paused);
        if (track == null) return;
        if (!paused) maybeStartPlayback(false);
        else track.pause();
    }

    public void flush() {
        if (!open) return;
        synchronized (mutex) {
            playing = false;
            framesBufferedBeforePlay = 0;
            trackEndReached = false;
            trackHasEnded = false;
        }
        if (createFailed) {
            createAudioTrack();
        } else {
            if (track == null) return;
            track.pause();
            destroyAudioTrack();
            createAudioTrack();
        }
        synchronized (mutex) {
            getAndResetUnderrunCount();
            ignoreUnderruns = 0;
            ignoreUnderrunsForFrames = 0;
        }
        onFlush();
    }

    public void destroy() {
        synchronized (mutex) {
            playing = false;
            paused = true;
            open = false;
        }
        if (track == null) return;
        destroyAudioTrack();
        onDestroy();
        if (handlerThread != null) {
            handlerThread.quitSafely();
            handlerThread = null;
            handler = null;
        }
    }

    public void trackHasEnded() {
        checkUnderrun();
        boolean start = false;
        synchronized (mutex) {
            trackHasEnded = true;
            trackEndReached = false;
            if (ignoreUnderrunsAfterEndOfStreamMs > 0) {
                ignoreUnderruns = 1;
                ignoreUnderrunsForFrames = Math.min(sampleRate, 1_000_000) * Math.min(ignoreUnderrunsAfterEndOfStreamMs, 1000) / 1000;
            }
            if (track != null) {
                start = track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING;
                if (start) playing = true;
            }
        }
        if (start) maybeStartPlayback(true);
    }

    public void setOptions(boolean stopAtEndOfStream, int ignoreUnderrunsAfterEndOfStreamMs) {
        stopPlaybackAtEndOfStream = stopAtEndOfStream;
        this.ignoreUnderrunsAfterEndOfStreamMs = ignoreUnderrunsAfterEndOfStreamMs;
    }

    public void setOptions(boolean stopAtEndOfStream) { stopPlaybackAtEndOfStream = stopAtEndOfStream; }

    public void pauseAtShutdown() {
        try {
            if (track != null) track.pause();
        } catch (IllegalStateException ignored) {
            // The track was already released.
        }
    }

    public int getQueuedSize() {
        if (track == null) return 0;
        synchronized (mutex) {
            if (!playing) return framesBufferedBeforePlay;
            int marker = track.getNotificationMarkerPosition();
            if (marker == 0) marker = markerFallbackPosition;
            return Math.max(0, marker - track.getPlaybackHeadPosition());
        }
    }

    public boolean isPlaying() {
        synchronized (mutex) {
            return track != null && playing && getQueuedSize() > 0;
        }
    }

    public int getFreeSize() {
        return track == null ? 0 : bufferSizeInBytes - getQueuedSize() * bytesPerFrame;
    }

    public int getPosition() {
        if (track == null) return 0;
        synchronized (mutex) {
            return Math.max(0, track.getPlaybackHeadPosition());
        }
    }

    // The core owns volume in software; the sink always reports full scale.
    public void setVolume(int volume) {}

    public int getVolume() { return SPOTIFY_MAX_VOLUME; }

    @Override public void onMarkerReached(AudioTrack reached) {
        if (!open) return;
        synchronized (mutex) {
            if (!open || track == null || reached != track || inUnderrun) return;
            if (trackHasEnded) {
                if (stopPlaybackAtEndOfStream) trackEndReached = true;
                return;
            }
            int underruns = getAndResetUnderrunCount();
            if (underruns > 0) {
                onBufferUnderrun(ignoreUnderruns == 0 ? underruns : 0);
                inUnderrun = true;
            }
            if (ignoreUnderruns > 0) ignoreUnderruns--;
        }
    }

    @Override public void onPeriodicNotification(AudioTrack track) {}

    private void createAudioTrack() {
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioFormat format = new AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(channelConfig)
                .setEncoding(sampleFormat)
                .build();
        AudioTrack created = new AudioTrack(attributes, format, bufferSizeInBytes, AudioTrack.MODE_STREAM, AudioManagerSession.NONE);
        if (created.getState() == AudioTrack.STATE_UNINITIALIZED) {
            created.release();
            createFailed = true;
            Log.w(TAG, "audio: AudioTrack creation failed");
            return;
        }
        createFailed = false;
        track = created;
        track.setPlaybackPositionUpdateListener(this, handler);
        synchronized (mutex) {
            markerFallbackPosition = 0;
            sdkUnderrunCount = 0;
        }
    }

    private void destroyAudioTrack() {
        if (track == null) return;
        synchronized (mutex) {
            playing = false;
            trackEndReached = false;
            trackHasEnded = false;
            ignoreUnderruns = 0;
            ignoreUnderrunsForFrames = 0;
            track.setPlaybackPositionUpdateListener(null, handler);
            track.flush();
            track.stop();
            track.release();
            track = null;
        }
    }

    private void maybeStartPlayback(boolean force) {
        if (paused || !playing) return;
        synchronized (mutex) {
            if (track != null && (framesBufferedBeforePlay >= MINIMUM_FRAMES_BEFORE_PLAY || trackHasEnded || force)) {
                track.play();
                framesBufferedBeforePlay = 0;
            }
        }
    }

    private void checkUnderrun() {
        synchronized (mutex) {
            if (inUnderrun && playing && track != null) {
                try {
                    track.pause();
                } catch (IllegalStateException ignored) {
                    // Pausing a released track is harmless here.
                }
                inUnderrun = false;
                playing = false;
            }
        }
    }

    private void stopPlaybackAtTrackEnd() {
        synchronized (mutex) {
            try {
                track.pause();
            } catch (IllegalStateException ignored) {
                // Already stopped.
            }
            playing = false;
            trackEndReached = false;
            trackHasEnded = false;
            ignoreUnderruns = 0;
            ignoreUnderrunsForFrames = 0;
            framesBufferedBeforePlay = 0;
            getAndResetUnderrunCount();
        }
    }

    private int getAndResetUnderrunCount() {
        if (track == null) return 0;
        int count = track.getUnderrunCount();
        if (count <= sdkUnderrunCount) return 0;
        int delta = count - sdkUnderrunCount;
        sdkUnderrunCount = count;
        return delta;
    }

    // AudioManager.AUDIO_SESSION_ID_GENERATE is 0: let the platform allocate a session.
    private static final class AudioManagerSession {
        static final int NONE = 0;
    }
}
