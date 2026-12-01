package spatch;

import android.util.Base64;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;

/**
 * Step 0 of the headless-core spike (headless-core branch only): records the exact configuration and credential
 * objects Spotify hands to the native core at startup, so the standalone host can reproduce them. Patcher edits call
 * {@link #config} at the three native boundaries — the full-scope config, the authenticated-scope config, and the
 * stored credentials passed to createNativeSessionWithoutAp.
 *
 * Output goes to the app's own files dir (spatch-boot-capture.txt), reached through ActivityThread by reflection so
 * no Context needs threading in. The credential auth blob is written there and never to logcat; logcat gets only a
 * one-line marker naming each captured class.
 */
public final class BootCapture {
    private static final String TAG = "SpatchBoot";

    private BootCapture() {}

    public static void config(Object value) {
        if (value == null) return;
        try {
            StringBuilder out = new StringBuilder(value.getClass().getName()).append('\n');
            for (Class<?> c = value.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    out.append("  ").append(f.getName()).append(" = ").append(render(f.get(value))).append('\n');
                }
            }
            append(out.toString());
            Log.i(TAG, "captured " + value.getClass().getSimpleName());
        } catch (Throwable failed) {
            Log.w(TAG, "capture failed for " + value.getClass().getName(), failed);
        }
    }

    private static String render(Object v) {
        if (v == null) return "null";
        if (v instanceof byte[]) {
            byte[] b = (byte[]) v;
            return "byte[" + b.length + "] b64:" + Base64.encodeToString(b, Base64.NO_WRAP);
        }
        if (v instanceof Object[]) return java.util.Arrays.deepToString((Object[]) v);
        return String.valueOf(v);
    }

    private static synchronized void append(String block) throws Exception {
        Object app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        File dir = (File) app.getClass().getMethod("getFilesDir").invoke(app);
        File file = new File(dir, "spatch-boot-capture.txt");
        try (FileOutputStream os = new FileOutputStream(file, true)) {
            os.write(("=== " + System.currentTimeMillis() + " ===\n" + block + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }
}
