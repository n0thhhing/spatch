package com.spotify.playbacknative;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

public final class MediaCodecFileDecompressor {
    private static final int WAIT_US = 10_000;
    private static volatile long lastSeekSampleUs = -1;
    private final File cache;
    private long nThis;
    private MediaExtractor source;
    private MediaCodec decoder;
    private MediaFormat format;
    private MediaCodec.BufferInfo bufferInfo;
    private boolean inputEnded;
    private boolean outputEnded;

    public MediaCodecFileDecompressor(Context context) { cache = context == null ? null : context.getCacheDir(); }

    public boolean open(String path) {
        destroy();
        try {
            Uri uri = Uri.parse(path);
            if (uri.getScheme() != null && !"file".equals(uri.getScheme())) return false;
            File file = new File(Objects.requireNonNull(uri.getPath())).getCanonicalFile();
            if (cache != null && !file.toPath().startsWith(cache.getCanonicalFile().toPath())) return false;
            source = new MediaExtractor();
            source.setDataSource(file.getPath());
            for (int index = 0; index < source.getTrackCount(); index++) {
                MediaFormat candidate = source.getTrackFormat(index);
                if ("audio/mpeg".equals(candidate.getString(MediaFormat.KEY_MIME))) {
                    format = candidate;
                    source.selectTrack(index);
                    decoder = MediaCodec.createDecoderByType(getMimeType());
                    decoder.configure(format, null, null, 0);
                    decoder.start();
                    bufferInfo = new MediaCodec.BufferInfo();
                    return true;
                }
            }
        } catch (IOException | RuntimeException error) {
            Log.e("SpatchOrbit", "Could not open the local test track", error);
        }
        destroy();
        return false;
    }

    public int getChannelCount() { return format.getInteger(MediaFormat.KEY_CHANNEL_COUNT); }
    public int getSampleRate() { return format.getInteger(MediaFormat.KEY_SAMPLE_RATE); }
    public long getDurationUs() { return format.getLong(MediaFormat.KEY_DURATION); }
    public String getMimeType() { return format.getString(MediaFormat.KEY_MIME); }

    public void decode() {
        if (decoder == null || outputEnded) return;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            if (!inputEnded) queueInput();
            int index = decoder.dequeueOutputBuffer(bufferInfo, WAIT_US);
            if (index < 0) continue;
            outputEnded = (bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            try {
                ByteBuffer output = decoder.getOutputBuffer(index);
                onOutputBuffer(output, bufferInfo.offset, bufferInfo.size, outputEnded);
            } finally {
                decoder.releaseOutputBuffer(index, false);
            }
            return;
        }
        outputEnded = true;
        Log.e("SpatchOrbit", "MP3 decoder timed out");
        onOutputBuffer(ByteBuffer.allocateDirect(1), 0, 0, true);
    }

    private void queueInput() {
        int index = decoder.dequeueInputBuffer(WAIT_US);
        if (index < 0) return;
        ByteBuffer input = Objects.requireNonNull(decoder.getInputBuffer(index));
        int size = source.readSampleData(input, 0);
        if (size < 0) {
            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            inputEnded = true;
        } else {
            decoder.queueInputBuffer(index, 0, size, source.getSampleTime(), 0);
            source.advance();
        }
    }

    public void seekToUs(long position) {
        if (decoder == null) return;
        source.seekTo(position, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
        decoder.flush();
        inputEnded = false;
        outputEnded = false;
        lastSeekSampleUs = source.getSampleTime();
    }

    public static void resetSeekObservation() { lastSeekSampleUs = -1; }

    public static long lastSeekSampleUs() { return lastSeekSampleUs; }

    public void destroy() {
        if (decoder != null) {
            decoder.release();
            decoder = null;
        }
        if (source != null) {
            source.release();
            source = null;
        }
        inputEnded = false;
        outputEnded = false;
        format = null;
    }

    private native void onOutputBuffer(ByteBuffer audio, int offset, int size, boolean end);
}
