package spatch;

import android.app.Activity;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.FrameMetrics;
import android.view.View;
import android.view.ViewGroup;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * What happened lately, kept in memory so a problem can be reported after the fact: playback and audio changes,
 * output devices coming and going, slow frames, the last crash and the player's measured layout. Nothing is sent
 * anywhere; the report leaves the phone only when its owner copies or shares it.
 */
final class DevLog {
    /** The commit the patches were built from; the patcher fills it in, and a local build leaves the marker. */
    private static final String PATCHES = "@SPATCH_PATCHES@";
    private static final int KEPT = 250;
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();
    private static final String CRASH = "dev_last_crash";
    private static boolean started;
    private static volatile String layout = "";
    private static long frames, slowFrames, worstFrameNs;
    /** Secrets that could reach a log line: header values, query parameters and anything shaped like a token. */
    private static final Pattern SECRET = Pattern.compile(
        "(?i)((?:token|authorization|password|secret|cookie)[\"']?\\s*[=:]\\s*(?:bearer\\s+)?|bearer\\s+)[^\\s,&\"']+|[A-Za-z0-9_+=\\-]{48,}");

    static synchronized void note(String area, String text) {
        if (EVENTS.size() >= KEPT) EVENTS.removeFirst();
        EVENTS.addLast(new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(new Date()) + "  " + area + "  " + text);
    }

    static synchronized String recent(int most) {
        StringBuilder out = new StringBuilder();
        int skip = Math.max(0, EVENTS.size() - most);
        for (String line : EVENTS) if (skip > 0) skip--; else out.append(line).append('\n');
        return out.length() == 0 ? "Nothing yet\n" : out.toString();
    }

    static String patches() {
        return PATCHES.charAt(0) == '@' || PATCHES.isEmpty() ? "local" : PATCHES.substring(0, Math.min(7, PATCHES.length()));
    }

    static void start(Activity activity, SharedPreferences prefs) {
        try {
            // Each new activity has its own window; the rest is for the life of the process.
            activity.getWindow().addOnFrameMetricsAvailableListener((window, metrics, dropped) -> {
                long took = metrics.getMetric(FrameMetrics.TOTAL_DURATION);
                frames++;
                if (took > 32_000_000L) slowFrames++;
                worstFrameNs = Math.max(worstFrameNs, took);
            }, new Handler(Looper.getMainLooper()));
        } catch (RuntimeException unsupported) {
            note("dev", "No frame timing: " + unsupported);
        }
        if (started) {
            note("app", "New screen");
            return;
        }
        started = true;
        note("app", "Started, patches " + patches());
        Context app = activity.getApplicationContext();
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                java.io.StringWriter written = new java.io.StringWriter();
                error.printStackTrace(new java.io.PrintWriter(written));
                String trace = written.toString();
                prefs.edit().putString(CRASH, new Date() + " on " + thread.getName() + ", patches " + patches() + "\n"
                    + trace.substring(0, Math.min(6000, trace.length())) + "\nBefore it:\n" + recent(30)).commit();
            } catch (Throwable ignored) {
                // The app is already failing; the usual handler below still has to run.
            }
            if (before != null) before.uncaughtException(thread, error);
        });
        try {
            AudioManager audio = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            audio.registerAudioDeviceCallback(new AudioDeviceCallback() {
                @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                    for (AudioDeviceInfo d : added) if (d.isSink()) note("output", "added " + device(d.getType()));
                }
                @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                    for (AudioDeviceInfo d : removed) if (d.isSink()) note("output", "removed " + device(d.getType()));
                }
            }, new Handler(Looper.getMainLooper()));
            app.registerComponentCallbacks(new ComponentCallbacks2() {
                @Override public void onTrimMemory(int level) { note("memory", "Android asked to trim, level " + level); }
                @Override public void onConfigurationChanged(Configuration config) {}
                @Override public void onLowMemory() { note("memory", "Android is low on memory"); }
            });
        } catch (RuntimeException unavailable) {
            note("dev", "Not watching outputs: " + unavailable);
        }
    }

    private static String device(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "phone speaker";
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "earpiece";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return "Bluetooth";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "Bluetooth call audio";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: return "wired headphones";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "wired headset";
            case AudioDeviceInfo.TYPE_USB_HEADSET: return "USB headset";
            case AudioDeviceInfo.TYPE_USB_DEVICE: return "USB audio";
            default: return "type " + type;
        }
    }

    /** Keeps the player's rows as they were laid out, in dp: call it while the player is still on screen. */
    static void measured(View disc) {
        if (disc == null || !(disc.getParent() instanceof ViewGroup)) return;
        ViewGroup column = (ViewGroup) disc.getParent();
        float density = column.getResources().getDisplayMetrics().density;
        StringBuilder out = new StringBuilder("Column ").append(Math.round(column.getWidth() / density)).append(" x ")
            .append(Math.round(column.getHeight() / density)).append(" dp, padding top ").append(Math.round(column.getPaddingTop() / density))
            .append(" bottom ").append(Math.round(column.getPaddingBottom() / density)).append('\n');
        for (int i = 0; i < column.getChildCount(); i++) {
            View row = column.getChildAt(i);
            String name = row == disc ? "Cover" : row.getClass().getSimpleName();
            out.append(name.isEmpty() ? "View" : name)
                .append(": y ").append(Math.round(row.getTop() / density))
                .append(", height ").append(Math.round(row.getHeight() / density));
            if (row.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) row.getLayoutParams();
                out.append(", margin ").append(Math.round(m.topMargin / density)).append('/').append(Math.round(m.bottomMargin / density));
            }
            out.append(", padding ").append(Math.round(row.getPaddingTop() / density)).append('/').append(Math.round(row.getPaddingBottom() / density));
            if (row.getTranslationY() != 0) out.append(", shifted ").append(Math.round(row.getTranslationY() / density));
            if (row.getVisibility() != View.VISIBLE) out.append(", hidden");
            out.append('\n');
        }
        layout = out.toString();
    }

    static String lastCrash(SharedPreferences prefs) {
        return prefs.getString(CRASH, "");
    }

    static void forgetCrash(SharedPreferences prefs) {
        prefs.edit().remove(CRASH).apply();
    }

    /** The whole report. It reads this app's system log, so call it off the main thread. */
    static String report(Context context, SharedPreferences prefs, String state) {
        StringBuilder out = new StringBuilder("Spatch report, ").append(new Date())
            .append("\nPatches ").append(patches()).append(" · core ").append(SpatchUi.nativeBuild())
            .append('\n').append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        try {
            android.util.DisplayMetrics screen = context.getResources().getDisplayMetrics();
            out.append("Screen ").append(screen.widthPixels).append(" x ").append(screen.heightPixels).append(" px, density ").append(screen.density)
                .append(", font scale ").append(context.getResources().getConfiguration().fontScale)
                .append(", animation scale ").append(android.provider.Settings.Global.getFloat(context.getContentResolver(), android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)).append('\n');
            Runtime vm = Runtime.getRuntime();
            out.append("Memory ").append((vm.totalMemory() - vm.freeMemory()) >> 20).append(" of ").append(vm.maxMemory() >> 20).append(" MB\n");
            out.append("Frames ").append(frames).append(", over 32 ms ").append(slowFrames).append(", worst ").append(worstFrameNs / 1_000_000).append(" ms\n");
            PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            out.append("Battery saver ").append(power.isPowerSaveMode());
            if (Build.VERSION.SDK_INT >= 29) out.append(", thermal status ").append(power.getCurrentThermalStatus());
            out.append(", unrestricted in background ").append(power.isIgnoringBatteryOptimizations(context.getPackageName())).append('\n');
            AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            out.append("Outputs:");
            for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) out.append(' ').append(device(d.getType())).append(';');
            out.append("\nMedia volume ").append(audio.getStreamVolume(AudioManager.STREAM_MUSIC)).append('/').append(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
                .append(", music active ").append(audio.isMusicActive()).append('\n');
        } catch (RuntimeException partial) {
            out.append("(device details unavailable: ").append(partial).append(")\n");
        }
        out.append("\nNOW\n").append(state);
        // Only switches and numbers: text settings can hold names, links and sign-in details.
        out.append("\n\nSETTINGS\n");
        for (Map.Entry<String, ?> pref : new TreeMap<>(prefs.getAll()).entrySet()) {
            Object value = pref.getValue();
            if (value instanceof Boolean || value instanceof Integer || value instanceof Float) out.append(pref.getKey()).append('=').append(value).append("  ");
        }
        out.append("\n\nPLAYER LAYOUT (when last closed)\n").append(layout.isEmpty() ? "Open and close the player first\n" : layout);
        out.append("\nEVENTS\n").append(recent(KEPT));
        String crash = lastCrash(prefs);
        if (!crash.isEmpty()) out.append("\nLAST CRASH\n").append(crash).append('\n');
        out.append("\nSYSTEM LOG\n").append(systemLog(150));
        return SECRET.matcher(out).replaceAll("$1…");
    }

    /** The newest lines of this app's own log that concern Spatch, audio output or a crash. */
    private static String systemLog(int most) {
        ArrayDeque<String> kept = new ArrayDeque<>();
        Pattern wanted = Pattern.compile("(?i)spatch|CoreBridge|Lyrics|audio_tap|AudioTrack|AAudio|AudioStream|AndroidRuntime|FATAL");
        try {
            Process process = new ProcessBuilder("logcat", "-d", "-v", "time", "-t", "3000").redirectErrorStream(true).start();
            try (BufferedReader lines = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"))) {
                for (String line; (line = lines.readLine()) != null; ) {
                    if (!wanted.matcher(line).find()) continue;
                    if (kept.size() >= most) kept.removeFirst();
                    kept.addLast(line.substring(0, Math.min(300, line.length())));
                }
            } finally {
                process.destroy();
            }
        } catch (Exception unreadable) {
            return "Unreadable: " + unreadable + "\n";
        }
        StringBuilder out = new StringBuilder();
        for (String line : kept) out.append(line).append('\n');
        return out.toString();
    }
}
