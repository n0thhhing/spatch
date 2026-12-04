package com.spotify.playbacknative;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import java.util.concurrent.atomic.AtomicInteger;

public final class AudioDriver {
    private static final int PCM16 = 16;
    private static final int FULL_VOLUME = 65535;
    public static volatile boolean sUsingOboe;
    private long nThis;
    private AudioTrack output;
    private int bytesPerFrame;
    private int sampleRate;
    private int toneHz;
    private long toneFrame;
    private long writtenFrames;
    private int volume = FULL_VOLUME;
    private int appliedVolume = -1;
    private boolean started;
    private boolean paused;
    private boolean stopAtEnd;
    private boolean ending;
    private boolean firstSignal;
    private static final AtomicInteger rendered = new AtomicInteger();
    private static volatile AudioDriver active;

    public AudioDriver(Context context) {}

    public interface AudioDriverCallbacks {
        boolean requestAudioFocus(AudioFeatures features);
        void abandonAudioFocus();
        boolean maybeAbandonAudioFocus();
    }

    public AudioDriverCallbacks getAudioDriverCallbacks() { return null; }

    public synchronized int open(int rate, int channels, int format, int stream, int content) {
        if ((format != PCM16 && format != 17) || (channels != 1 && channels != 2)) return 0;
        release();
        int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int minimum = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) return 0;
        bytesPerFrame = channels * Short.BYTES;
        sampleRate = rate;
        output = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate).setChannelMask(mask).build())
                .setBufferSizeInBytes(Math.max(minimum, rate * bytesPerFrame / 10))
                .setTransferMode(AudioTrack.MODE_STREAM).build();
        if (output.getState() != AudioTrack.STATE_INITIALIZED) {
            release();
            return 0;
        }
        applyVolume();
        active = this;
        return PCM16;
    }

    public void open(int rate, int channels, int stream, int content) { open(rate, channels, PCM16, stream, content); }
    public void open(int rate, int channels, int stream) { open(rate, channels, stream, 0); }
    public void open(int rate, int channels) { open(rate, channels, 0); }

    public synchronized int write(byte[] pcm, int length) {
        if (output == null) return 0;
        int accepted = output.write(pcm, 0, length, AudioTrack.WRITE_NON_BLOCKING);
        if (accepted <= 0) return accepted;
        writtenFrames += accepted / bytesPerFrame;
        if (!firstSignal) {
            for (int i = 0; i + 1 < accepted; i += Short.BYTES) {
                if (pcm[i] != 0 || pcm[i + 1] != 0) {
                    firstSignal = true;
                    break;
                }
            }
        }
        observeTone(pcm, accepted);
        return accepted;
    }

    private void observeTone(byte[] pcm, int count) {
        int firstCrossing = 0;
        int lastCrossing = 0;
        int crossings = 0;
        int previous = 0;
        for (int offset = 0; offset + bytesPerFrame <= count; offset += bytesPerFrame) {
            int sample = (short) ((pcm[offset] & 0xff) | (pcm[offset + 1] << 8));
            if (offset > 0 && previous <= 0 && sample > 0) {
                lastCrossing = offset / bytesPerFrame;
                if (crossings++ == 0) firstCrossing = lastCrossing;
            }
            previous = sample;
        }
        if (crossings >= 4) {
            int frequency = sampleRate * (crossings - 1) / (lastCrossing - firstCrossing);
            // Refresh a transient estimate when the signal settles, while ignoring minor sample jitter.
            if (Math.abs(toneHz - frequency) > 25) {
                toneHz = frequency;
                toneFrame = writtenFrames;
            }
        }
    }

    public synchronized void startPlayback() {
        started = true;
        if (output != null && !paused) output.play();
    }

    public synchronized void stopPlayback() {
        started = false;
        if (output != null) output.pause();
    }

    public synchronized void setPaused(boolean value) {
        paused = value;
        if (output == null) return;
        if (paused) output.pause();
        else if (started) output.play();
    }

    public void pauseAtShutdown() { setPaused(true); }

    public synchronized void flush() {
        if (output != null) {
            observePosition();
            output.pause();
            output.flush();
            writtenFrames = 0;
            toneHz = 0;
            ending = false;
            firstSignal = false;
            if (started && !paused) output.play();
        }
        onFlush();
    }

    public synchronized void destroy() {
        release();
        onDestroy();
    }

    private void release() {
        if (active == this) active = null;
        if (output != null) {
            observePosition();
            output.release();
            output = null;
        }
        appliedVolume = -1;
        writtenFrames = 0;
        toneHz = 0;
        started = false;
        paused = false;
        ending = false;
        firstSignal = false;
    }

    public synchronized void setOptions(boolean stopAtEndOfStream, int ignoreUnderrunMillis) {
        stopAtEnd = stopAtEndOfStream;
    }

    public void setOptions(boolean stopAtEndOfStream) { setOptions(stopAtEndOfStream, 0); }

    public synchronized void trackHasEnded() { ending = true; }

    public synchronized boolean isPlaying() {
        return output != null && output.getPlayState() == AudioTrack.PLAYSTATE_PLAYING
                && !(ending && stopAtEnd && getQueuedSize() == 0);
    }

    public synchronized int getPosition() {
        if (output == null) return 0;
        return observePosition();
    }

    private int observePosition() {
        int position = output.getPlaybackHeadPosition();
        if (firstSignal && volume > 0) rendered.accumulateAndGet(position, Math::max);
        return position;
    }

    public synchronized int getQueuedSize() {
        return (int) Math.max(0, writtenFrames - Integer.toUnsignedLong(getPosition()));
    }

    public synchronized int getFreeSize() {
        return output == null ? 0 : Math.max(0, output.getBufferSizeInFrames() - getQueuedSize()) * bytesPerFrame;
    }

    public synchronized void setVolume(int value) {
        volume = Math.max(0, Math.min(value, FULL_VOLUME));
        if (output != null) applyVolume();
    }

    private void applyVolume() {
        appliedVolume = output.setVolume(volume / (float) FULL_VOLUME) == AudioTrack.SUCCESS ? volume : -1;
    }

    public synchronized int getVolume() { return volume; }

    public static int renderedToneHz() {
        AudioDriver driver = active;
        if (driver == null) return 0;
        synchronized (driver) {
            // Report a tone only after the playback head passes the buffer where it was measured.
            return driver.output != null && driver.volume > 0
                    && driver.observePosition() >= driver.toneFrame ? driver.toneHz : 0;
        }
    }

    public static int outputVolume() {
        AudioDriver driver = active;
        if (driver == null) return -1;
        synchronized (driver) {
            return driver.appliedVolume;
        }
    }

    public static boolean isOutputOpen() { return active != null; }

    public static boolean isOutputPaused() {
        AudioDriver driver = active;
        if (driver == null) return false;
        synchronized (driver) {
            return driver.output != null && driver.output.getPlayState() == AudioTrack.PLAYSTATE_PAUSED;
        }
    }

    public static int playbackHeadFrames() {
        AudioDriver driver = active;
        if (driver == null) return -1;
        synchronized (driver) {
            return driver.output == null ? -1 : driver.observePosition();
        }
    }

    public static void resetObservation() { rendered.set(0); }

    public static int renderedSignalFrames() {
        AudioDriver current = active;
        if (current != null) current.getPosition();
        return rendered.get();
    }

    private native void onBufferUnderrun(int frames);
    private native void onDestroy();
    private native void onFlush();
}
