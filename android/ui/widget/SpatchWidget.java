package spatch;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Spatch's home-screen widgets (4x2 and 4x1), listed beside Spotify's own, which are left alone. They are the old
 * Spatch's widget design: a cover filling the whole widget (a blurred backdrop behind it on the 4x1), playing
 * bars that bounce, a heart, and the scallop play button that morphs between five and nine lobes and keeps
 * turning. The layouts, animations and drawables are added to the app by the patch (java/widget/res); the
 * launcher runs those animations itself, so they move while no Spatch code runs. What is drawn here: colours from
 * the wallpaper or the playing cover, the blurred backdrop, and the app's own icons. A song change writes the new song into the
 * hidden one of two slots and flips to it (the ViewFlippers slide the old one out). State arrives from the Rust
 * player whenever it changes (SpatchUi.onNativeChange), even with the app in the background.
 */
public class SpatchWidget extends AppWidgetProvider {
    private static final String PREVIOUS = "spatch.widget.PREVIOUS", TOGGLE = "spatch.widget.TOGGLE", NEXT = "spatch.widget.NEXT", LIKE = "spatch.widget.LIKE";
    private static final String ACT_PLAY = "spatch.action.PLAY", ACT_PAUSE = "spatch.action.PAUSE", ACT_TOGGLE = "spatch.action.TOGGLE";
    private static final String ACT_NEXT = "spatch.action.NEXT", ACT_PREVIOUS = "spatch.action.PREVIOUS", ACT_SEEK = "spatch.action.SEEK";
    private static final String ACT_PLAY_URI = "spatch.action.PLAY_URI", ACT_SHUFFLE = "spatch.action.SHUFFLE", ACT_REPEAT = "spatch.action.REPEAT", ACT_QUEUE = "spatch.action.QUEUE";
    private static final String PREFS = "spatch_widget", COVER_FILE = "spatch_widget_cover.png";
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final ExecutorService WAKE = Executors.newSingleThreadExecutor();
    private static final int PAUSE_ACTION = 0, RESUME_ACTION = 1, PREVIOUS_ACTION = 2, NEXT_ACTION = 3, SEEK_ACTION = 4, SHUFFLE_ACTION = 5, REPEAT_ACTION = 6, PLAY_ACTION = 7, QUEUE_ACTION = 9;
    private static final long FLIP_MS = 420; // the slide animations (320 ms) plus margin
    private static volatile Context app;
    /** True once the UI has started, which means the Rust library is loaded; before that no native method may run. */
    private static volatile boolean ready;
    private static boolean persistedLoaded;
    private static long seen = -1, checkedAt, flipAt = -FLIP_MS, positionMs;
    private static boolean playing, placed;
    private static String title = "", artist = "", coverUrl = "", uri = "", trackContext = "", lastPushedKey = "";
    private static Bitmap cover, squareCover, backdrop, cachedPlaceholder;
    /** Two song slots for the flip: the shown one and the one that slid out. */
    private static int shown;
    private static final String[] slotKey = new String[2], slotTitle = new String[2], slotArtist = new String[2];
    private static final Bitmap[] slotArt = new Bitmap[2];
    /** Colours derived from the current cover: background, accent, second accent, and what sits on the accent. */
    private static int coverBackground = 0xFF1D1A2A, coverAccent = 0xFFD0BCFF, coverAccent2 = 0xFFE8DEFF, coverOnAccent = 0xFF14121C;
    /** The colours being drawn with: the cover's, or the system's (applyStyle). `ink` is for titles and glyphs. */
    private static int background = 0xFF1D1A2A, accent = 0xFFD0BCFF, accent2 = 0xFFE8DEFF, onAccent = 0xFF14121C, ink = 0xFFF3EEFF;
    private static boolean lightTheme, materialIcons;
    /** What the cached bitmaps below were drawn for; they are redrawn when it changes. */
    private static String styleKey = "";
    private static Bitmap backdropArt;
    private static Bitmap skipPrevious, skipNext, seatedPrevious, seatedNext, centerPlay, centerPause;
    /** Whether a skip is possible right now (from the player state); dims the button rather than disabling it. */
    private static boolean canNext = true, canPrevious = true;

    /** Whether the song is in Liked Songs: 1 yes, 0 no, -1 not known. */
    private static volatile int liked = -1;
    /** Set when something only the widget knows about changed, so the next refresh pushes without a new player state. */
    private static boolean redraw;

    /** Remembers a context to draw with; the receiver calls this. */
    static void attach(Context context) {
        if (app == null) app = context.getApplicationContext();
        OfficialPlayback.init(context);
    }

    /** The UI calls this once it is up, which also means the Rust app is loaded. */
    static void uiStarted(Context context) {
        attach(context);
        ready = true;
    }

    /** A player change from Rust, on any thread. Cheap when no widget is on a home screen. */
    static void changed() {
        Context context = app;
        if (context == null) return;
        WORK.execute(() -> refresh(context, false));
    }

    private static void refresh(Context context, boolean force) {
        try {
            // Rust reports every player change; ask the system for widgets at most every 10 s while none is placed.
            long now = SystemClock.uptimeMillis();
            if (!force && !placed && now - checkedAt < 10000) return;
            checkedAt = now;
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] big = manager.getAppWidgetIds(new ComponentName(context, SpatchWidget.class));
            int[] small = manager.getAppWidgetIds(new ComponentName(context, SpatchWidgetSmall.class));
            placed = big.length + small.length > 0;
            if (!placed) return;
            loadPersisted(context);
            String[] s = ready || OfficialPlayback.enabled() ? SpatchUi.widgetState(force ? -1 : seen) : null;
            if (s != null) {
                seen = Long.parseLong(s[0]);
                if (!s[2].isEmpty()) {
                    String url = s[5];
                    Bitmap freshCover = null;
                    if (!url.equals(coverUrl) || cover == null) {
                        coverUrl = url;
                        freshCover = fetch(url);
                        if (freshCover != null) {
                            cover = freshCover;
                            colors(cover);
                            squareCover = square(cover);
                            cover = squareCover;
                        } else if (url.isEmpty()) {
                            cover = null; squareCover = null;
                            colors(null);
                        }
                    }
                    title = s[2]; artist = s[3]; uri = s[1]; trackContext = s[13];
                    positionMs = parsePos(s[9]);
                    playing = Boolean.parseBoolean(s[6]);
                    canNext = Boolean.parseBoolean(s[16]); canPrevious = Boolean.parseBoolean(s[17]);
                    liked = ready && uri.startsWith("spotify:") ? SpatchUi.nativeSaved(uri) : -1;
                    savePersisted(context, freshCover);
                } else {
                    playing = false;
                }
            } else if (!force && !redraw) {
                return;
            }
            applyStyle(context);
            String pushedKey = styleKey + '\n' + title + '\n' + artist + '\n' + coverUrl + '\n' + playing + '\n' + canNext + '\n' + canPrevious + '\n' + liked;
            redraw = false;
            if (!force && pushedKey.equals(lastPushedKey)) return;
            lastPushedKey = pushedKey;
            // A flip's slide-out must not be overwritten mid-animation: let it finish first.
            long wait = FLIP_MS - (SystemClock.uptimeMillis() - flipAt);
            if (wait > 0) try { Thread.sleep(wait); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            // Keyed by title only: a cover or artist arriving a moment later updates the shown slot instead of flipping again.
            boolean flip = false;
            if (!title.equals(slotKey[shown])) {
                if (slotKey[shown] != null) { shown = 1 - shown; flipAt = SystemClock.uptimeMillis(); flip = true; }
                slotKey[shown] = title;
            }
            slotTitle[shown] = title.isEmpty() ? "Spatch" : title;
            slotArtist[shown] = title.isEmpty() ? "Nothing playing" : artist;
            slotArt[shown] = squareCover != null ? squareCover : placeholder();
            // One RemoteViews per layout, pushed to every instance of it at once instead of redrawn per widget id.
            push(context, manager, big, "spatch_widget", flip, 14, 16, 160);
            push(context, manager, small, "spatch_widget_small", flip, 8, 12, 128);
        } catch (RuntimeException e) {
            android.util.Log.e("SpatchWidget", "refresh failed", e);
        }
    }

    /**
     * The cover is always a square: its side follows the widget's actual size (the launcher reports it per widget), leaving
     * room for the controls. One RemoteViews still goes to every widget of the same layout and size.
     */
    private static void push(Context context, AppWidgetManager manager, int[] ids, String layout, boolean flip, int pad, int gap, int controls) {
        // Key: negative = the tall layout at that cover side; positive or 0 = the normal layout.
        java.util.Map<Integer, java.util.List<Integer>> bySize = new java.util.TreeMap<>();
        for (int id : ids) bySize.computeIfAbsent(artSize(context, manager, id, pad, gap, controls, layout.equals("spatch_widget")), k -> new java.util.ArrayList<>()).add(id);
        for (java.util.Map.Entry<Integer, java.util.List<Integer>> group : bySize.entrySet()) {
            int[] members = new int[group.getValue().size()];
            for (int i = 0; i < members.length; i++) members[i] = group.getValue().get(i);
            int key = group.getKey();
            manager.updateAppWidget(members, views(context, key < 0 ? "spatch_widget_tall" : layout, flip, Math.abs(key)));
        }
    }

    /** The cover's side in dp for one widget (negative for the tall layout), or 0 when the launcher hasn't said (the layout's own sizes then apply). */
    private static int artSize(Context context, AppWidgetManager manager, int id, int pad, int gap, int controls, boolean mayBeTall) {
        if (Build.VERSION.SDK_INT < 31) return 0;
        android.os.Bundle o = manager.getAppWidgetOptions(id);
        boolean landscape = context.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        int h = o.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT : AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
        int w = o.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH : AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
        if (h <= 0) return 0;
        if (mayBeTall && w > 0 && (h >= w * .8f || w < 320)) { // tall or narrow: the title goes above the controls
            return -Math.max(56, Math.min(Math.min(w - 32, h - 32 - 14 - 56 - 60 - 12), 220));
        }
        int side = h - 2 * pad - 8; // the reported height includes the launcher's own inset
        if (w > 0) side = Math.min(side, w - 2 * pad - gap - controls);
        return Math.max(48, Math.min(side, 160));
    }

    /** The cover fills the 4x2 widget, so it is kept large enough not to smear. */
    private static final int COVER_PX = 512;

    private static Bitmap fetch(String url) {
        return CoreBridge.artwork(url, COVER_PX);
    }

    /** Deep background and vibrant primary + contrasting secondary accents derived from the cover. */
    private static void colors(Bitmap art) {
        if (art == null) { coverBackground = 0xFF1D1A2A; coverAccent = 0xFFD0BCFF; coverAccent2 = 0xFFE8DEFF; coverOnAccent = 0xFF14121C; return; }
        Bitmap tiny = Bitmap.createScaledBitmap(art, 12, 12, true);
        int[] pixels = new int[144];
        tiny.getPixels(pixels, 0, 12, 0, 0, 12, 12);
        tiny.recycle();
        float[] hsv = new float[3];
        long r = 0, g = 0, b = 0;
        float bestScore = -1, hue = 0, sat = 0;
        for (int c : pixels) {
            r += Color.red(c); g += Color.green(c); b += Color.blue(c);
            Color.colorToHSV(c, hsv);
            float sc = hsv[1] * (1f - Math.abs(hsv[2] - .65f));
            if (sc > bestScore) { bestScore = sc; hue = hsv[0]; sat = hsv[1]; }
        }
        if (bestScore < .08f) {
            Color.RGBToHSV((int) (r / pixels.length), (int) (g / pixels.length), (int) (b / pixels.length), hsv);
            hue = hsv[0]; sat = hsv[1];
        }
        float secScore = -1, secHue = (hue + 340) % 360, secSat = 0;
        for (int c : pixels) {
            Color.colorToHSV(c, hsv);
            float d = Math.abs(hsv[0] - hue);
            if (Math.min(d, 360f - d) >= 35f && hsv[1] >= .25f && hsv[2] >= .20f) {
                float sc = hsv[1] * (1f - Math.abs(hsv[2] - .65f));
                if (sc > secScore) { secScore = sc; secHue = hsv[0]; secSat = hsv[1]; }
            }
        }
        coverBackground = Color.HSVToColor(new float[] { hue, Math.min(sat, .6f), .2f });
        coverAccent = Color.HSVToColor(new float[] { hue, Math.max(.3f, Math.min(sat, .75f)), .96f });
        coverAccent2 = secScore > 0
            ? Color.HSVToColor(new float[] { secHue, Math.max(.3f, Math.min(secSat, .7f)), 1f })
            : Color.HSVToColor(new float[] { (hue + 340) % 360, Math.max(.25f, Math.min(sat, .6f)), 1f });
        coverOnAccent = Color.HSVToColor(new float[] { hue, .5f, .12f });
    }

    /**
     * Picks the colours and icon set and redraws what depends on them. With Material You on (the default, Android 12+)
     * the colours are the wallpaper's, light or dark with the system, like other widgets; otherwise the cover's.
     */
    private static void applyStyle(Context context) {
        android.content.SharedPreferences settings = context.getSharedPreferences("spatch_ui", Context.MODE_PRIVATE);
        boolean symbols = settings.getBoolean("material_icons", false);
        boolean light = false;
        if (Build.VERSION.SDK_INT >= 31 && settings.getBoolean("widget_material_you", true)) {
            int night = android.content.res.Resources.getSystem().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            light = night != android.content.res.Configuration.UI_MODE_NIGHT_YES;
            background = context.getColor(light ? android.R.color.system_accent2_50 : android.R.color.system_neutral2_800);
            accent = context.getColor(light ? android.R.color.system_accent1_600 : android.R.color.system_accent1_200);
            accent2 = context.getColor(light ? android.R.color.system_accent2_700 : android.R.color.system_accent2_200);
            onAccent = context.getColor(light ? android.R.color.system_accent1_0 : android.R.color.system_accent1_800);
            ink = context.getColor(light ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_50);
        } else {
            background = coverBackground; accent = coverAccent; accent2 = coverAccent2; onAccent = coverOnAccent;
            ink = 0xFFF3EEFF;
        }
        String key = symbols + "/" + light + "/" + background + "/" + accent + "/" + accent2 + "/" + onAccent + "/" + ink;
        if (!key.equals(styleKey)) {
            styleKey = key;
            lightTheme = light;
            materialIcons = symbols;
            skipPrevious = skip("previous", 108, false);
            skipNext = skip("next", 108, false);
            seatedPrevious = skip("previous", 120, true);
            seatedNext = skip("next", 120, true);
            centerPlay = center(false, 96);
            centerPause = center(true, 96);
            cachedPlaceholder = null;
            backdropArt = null;
            backdrop = null;
        }
        if (squareCover != backdropArt) {
            backdropArt = squareCover;
            backdrop = squareCover == null ? null : backdrop(squareCover);
        }
    }

    /** A setting that changes the widget's look was switched in the app. */
    static void styleChanged() {
        Context context = app;
        if (context != null) WORK.execute(() -> refresh(context, true));
    }

    /** getIdentifier walks the resource table by name; views() asks ~30 times per refresh, and ids never change at run time. */
    private static final java.util.concurrent.ConcurrentHashMap<String, Integer> IDS = new java.util.concurrent.ConcurrentHashMap<>();

    private static int id(Context context, String name, String type) {
        return IDS.computeIfAbsent(type + "/" + name, k -> context.getResources().getIdentifier(name, type, context.getPackageName()));
    }

    private static PendingIntent broadcast(Context context, String action) {
        Intent intent = new Intent(context, SpatchWidget.class).setAction(action);
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    // ---- drawing ----

    /** The cover at the size the widget needs (two covers travel per update, so it is capped). */
    private static Bitmap square(Bitmap art) {
        return Math.max(art.getWidth(), art.getHeight()) > COVER_PX ? Bitmap.createScaledBitmap(art, COVER_PX, COVER_PX, true) : art;
    }

    /** Clear over the top of the cover, running into the background colour under the title and controls. */
    private static Bitmap fade(int color) {
        int[] column = new int[100];
        for (int y = 0; y < column.length; y++) {
            // Dark text needs the light background to arrive sooner than light text needs the dark one.
            float k = Math.max(0f, Math.min(1f, lightTheme ? (y / 99f - .2f) / .45f : (y / 99f - .25f) / .6f));
            column[y] = (color & 0x00FFFFFF) | Math.round(247 * k) << 24;
        }
        return Bitmap.createBitmap(column, 1, column.length, Bitmap.Config.ARGB_8888);
    }

    /** With no cover: a tinted tile with the app's music note, cached until the style changes. */
    private static Bitmap placeholder() {
        if (cachedPlaceholder != null) return cachedPlaceholder;
        int px = 160;
        Bitmap out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, 0, px, px, (accent2 & 0x00FFFFFF) | 0x66000000, (accent & 0x00FFFFFF) | 0x33000000, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, px, px, paint);
        icon(canvas, "note", accent, px * .25f, px * .25f, px * .5f);
        return cachedPlaceholder = out;
    }


    /**
     * The player's backdrop idea at widget scale: the cover shrunk to a few pixels and smoothed back up (a cheap,
     * strong blur), under a scrim in the background colour so the text stays readable.
     */
    private static Bitmap backdrop(Bitmap art) {
        // A real blur on a small square (the view fills it without stretching), under a directional scrim so title and controls stay crisp.
        Bitmap out = Blur.soft(art, 96, 96, 7);
        Paint p = new Paint();
        int left = (background & 0x00FFFFFF) | (lightTheme ? 0xB0000000 : 0x80000000);
        int right = (background & 0x00FFFFFF) | (lightTheme ? 0xE0000000 : 0xCC000000);
        p.setShader(new LinearGradient(0, 0, out.getWidth(), 0, left, right, Shader.TileMode.CLAMP));
        new Canvas(out).drawRect(0, 0, out.getWidth(), out.getHeight(), p);
        return out;
    }

    // The geometric icons the widget uses, as crates/core/src/shapes.rs defines them (see Glyphs).
    private static final float[] PLAY = { -3, 7, 4, 20, 12, 7, 20 };
    private static final float[] PAUSE = { -4, 6, 5, 10, 5, 10, 19, 6, 19, -4, 14, 5, 18, 5, 18, 19, 14, 19 };
    private static final float[] PREVIOUS_GLYPH = { -3, 18.5f, 5, 7.5f, 12, 18.5f, 19, 2, 5, 5.5f, 5, 18.5f };
    private static final float[] NEXT_GLYPH = { -3, 5.5f, 5, 16.5f, 12, 5.5f, 19, 2, 19, 5.5f, 19, 18.5f };

    private static float[] shape(String key) {
        switch (key) {
            case "play": return PLAY;
            case "pause": return PAUSE;
            case "previous": return PREVIOUS_GLYPH;
            case "next": return NEXT_GLYPH;
            case "heart": return heartShape(true);
            case "heart-outline": return heartShape(false);
            default: return noteShape();
        }
    }

    private static float[] heartShape(boolean filled) {
        // The outline repeats its first point to close the stroke.
        int count = filled ? 48 : 49;
        float[] points = new float[1 + count * 2];
        points[0] = filled ? -count : count;
        for (int i = 0; i < count; i++) {
            double t = (i % 48) / 48.0 * Math.PI * 2;
            points[1 + i * 2] = 12f + .56f * (float) (16 * Math.pow(Math.sin(t), 3));
            points[2 + i * 2] = 11.2f - .56f * (float) (13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t));
        }
        return points;
    }

    /** Two stems joined by a beam, with a ring for each note head. */
    private static float[] noteShape() {
        float[] points = new float[9 + 2 * 35];
        float[] stems = { 4, 9, 17, 9, 5, 19, 3, 19, 15 };
        System.arraycopy(stems, 0, points, 0, stems.length);
        float[][] heads = { { 6, 18 }, { 16, 16 } };
        int at = stems.length;
        for (float[] head : heads) {
            points[at++] = 17;
            for (int i = 0; i <= 16; i++) {
                double a = i / 16.0 * Math.PI * 2;
                points[at++] = head[0] + 3 * (float) Math.cos(a);
                points[at++] = head[1] + 3 * (float) Math.sin(a);
            }
        }
        return points;
    }

    /** Draws the app's icon, in whichever icon set it is using, into the square of side `box` at (x, y). */
    private static void icon(Canvas canvas, String key, int color, float x, float y, float box) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        canvas.save();
        canvas.translate(x, y);
        if (!materialIcons || !MaterialIcons.draw(canvas, paint, key, color, box)) Glyphs.draw(canvas, paint, new Path(), shape(key), color, box);
        canvas.restore();
    }

    private static Bitmap heart(boolean filled, int color, int px) {
        Bitmap out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        icon(new Canvas(out), filled ? "heart" : "heart-outline", color, 0, 0, px);
        return out;
    }

    /** Shows the new heart at once, then saves; it flips back if Spotify refuses. */
    private void toggleLike(Context context) {
        PendingResult pending = goAsync();
        Context appCtx = context.getApplicationContext();
        WAKE.execute(() -> {
            try {
                loadPersisted(appCtx);
                // A widget can outlive the app's process: bring the core back, without starting playback.
                if (!ready && loadCore(appCtx)) ready = true;
                if (!ready) return;
                long deadline = SystemClock.uptimeMillis() + 6000;
                while (!(CoreBridge.hasTransport() && SpatchUi.connectNative())) {
                    if (SystemClock.uptimeMillis() >= deadline) return;
                    Thread.sleep(150);
                }
                String track = uri;
                if (!track.startsWith("spotify:")) return;
                int before = liked >= 0 ? liked : SpatchUi.nativeSaved(track);
                if (before < 0) return;
                showLiked(appCtx, track, 1 - before);
                if (!SpatchUi.nativeSave(track, before == 0)) showLiked(appCtx, track, before);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                Log.w("SpatchWidget", "like failed", e);
            } finally {
                if (pending != null) pending.finish();
            }
        });
    }

    /** A like made in the app, which the widget's heart should follow. */
    static void likedChanged(String track, boolean saved) {
        Context context = app;
        if (context != null) showLiked(context, track, saved ? 1 : 0);
    }

    private static void showLiked(Context context, String track, int value) {
        WORK.execute(() -> {
            if (!track.equals(uri)) return;
            liked = value;
            redraw = true;
            // seen is current, so this reads no new state that could still carry the old heart.
            refresh(context, false);
        });
    }

    /** Previous or next, on a faint round seat for the layouts where it sits on the cover. */
    private static Bitmap skip(String key, int px, boolean seated) {
        Bitmap out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        if (seated) {
            Paint seat = new Paint(Paint.ANTI_ALIAS_FLAG);
            seat.setColor((ink & 0x00FFFFFF) | 0x2C000000);
            new Canvas(out).drawCircle(px / 2f, px / 2f, px / 2f, seat);
        }
        float box = px * (seated ? .52f : .62f), at = (px - box) / 2;
        icon(new Canvas(out), key, ink, at, at, box);
        return out;
    }

    /** The play or pause glyph that sits on the scallop. */
    private static Bitmap center(boolean pause, int px) {
        Bitmap out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        icon(new Canvas(out), pause ? "pause" : "play", onAccent, 0, 0, px);
        return out;
    }

    /** For the Quick Settings tile: the same play/pause glyph the widget draws. */
    static Bitmap tileIcon(Context context, boolean pause, int px) {
        materialIcons = context.getSharedPreferences("spatch_ui", Context.MODE_PRIVATE).getBoolean("material_icons", false);
        return center(pause, px);
    }
    static boolean playing() { return playing; }
    static String title() { return title; }

    private static RemoteViews views(Context context, String layout, boolean flip, int artSide) {
        RemoteViews v = new RemoteViews(context.getPackageName(), id(context, layout, "layout"));
        int root = android.R.id.background;
        boolean modern = Build.VERSION.SDK_INT >= 31;
        if (modern) v.setColorStateList(root, "setBackgroundTintList", ColorStateList.valueOf(background));
        boolean full = !layout.equals("spatch_widget_small"); // the cover is the widget itself
        if (modern && artSide > 0 && !full) {
            for (String name : new String[] { "artwork", "thumbnail" }) {
                int artId = id(context, name, "id");
                v.setViewLayoutWidth(artId, artSide, android.util.TypedValue.COMPLEX_UNIT_DIP);
                v.setViewLayoutHeight(artId, artSide, android.util.TypedValue.COMPLEX_UNIT_DIP);
                v.setViewOutlinePreferredRadius(artId, 16f, android.util.TypedValue.COMPLEX_UNIT_DIP);
            }
        }
        String[][] slots = { { "title", "subtitle", "artwork" }, { "title2", "subtitle2", "thumbnail" } };
        for (int k = 0; k < 2; k++) {
            int i = flip ? k : shown;
            v.setTextViewText(id(context, slots[k][0], "id"), slotTitle[i] == null ? "" : slotTitle[i]);
            v.setTextColor(id(context, slots[k][0], "id"), ink);
            v.setTextViewText(id(context, slots[k][1], "id"), slotArtist[i] == null ? "" : slotArtist[i]);
            v.setTextColor(id(context, slots[k][1], "id"), full ? accent : accent2);
            if (slotArt[i] != null) v.setImageViewBitmap(id(context, slots[k][2], "id"), slotArt[i]);
        }
        // A ViewFlipper restarts its animation on every setDisplayedChild, so it is sent only on the flip itself.
        if (flip) {
            v.setDisplayedChild(id(context, "text_container", "id"), shown);
            v.setDisplayedChild(id(context, "metadata", "id"), shown);
        }
        if (full) v.setImageViewBitmap(id(context, "frame", "id"), fade(background));
        else if (backdrop != null) { v.setViewVisibility(id(context, "frame", "id"), View.VISIBLE); v.setImageViewBitmap(id(context, "frame", "id"), backdrop); }
        else v.setViewVisibility(id(context, "frame", "id"), View.GONE);
        // The launcher starts whichever animated scallop is shown: on play, five lobes morph to nine and keep turning;
        // on pause, five spring out of a circle. The equaliser bounces while playing.
        v.setViewVisibility(id(context, "spinner", "id"), playing ? View.VISIBLE : View.GONE);
        v.setViewVisibility(id(context, "image", "id"), playing ? View.GONE : View.VISIBLE);
        v.setViewVisibility(id(context, "header", "id"), playing ? View.VISIBLE : View.GONE);
        if (modern) {
            ColorStateList tint = ColorStateList.valueOf(accent);
            for (String name : new String[] { "spinner", "image", "text1", "text2", "icon_view" }) v.setColorStateList(id(context, name, "id"), "setIndeterminateTintList", tint);
        }
        if (modern) v.setColorStateList(id(context, "header", "id"), "setBackgroundTintList", ColorStateList.valueOf(background & 0x00FFFFFF | 0xCC000000));
        if (modern && full) v.setColorStateList(android.R.id.button1, "setBackgroundTintList", ColorStateList.valueOf(background & 0x00FFFFFF | 0xCC000000));
        v.setImageViewBitmap(android.R.id.button1, heart(liked == 1, liked == 1 ? accent : ink, 72));
        v.setInt(android.R.id.button1, "setImageAlpha", liked < 0 ? 110 : 255);
        v.setContentDescription(android.R.id.button1, liked == 1 ? "Remove from Liked Songs" : "Add to Liked Songs");
        v.setOnClickPendingIntent(android.R.id.button1, broadcast(context, LIKE));
        int icon = id(context, "icon", "id");
        v.setImageViewBitmap(icon, playing ? centerPause : centerPlay);
        v.setContentDescription(id(context, "play_button", "id"), playing ? "Pause" : "Play");
        int prevId = id(context, "previous_button", "id"), nextId = id(context, "next_button", "id");
        v.setImageViewBitmap(prevId, full ? seatedPrevious : skipPrevious);
        v.setImageViewBitmap(nextId, full ? seatedNext : skipNext);
        v.setInt(prevId, "setImageAlpha", canPrevious ? 255 : 110);
        v.setInt(nextId, "setImageAlpha", canNext ? 255 : 110);
        v.setBoolean(prevId, "setEnabled", canPrevious);
        v.setBoolean(nextId, "setEnabled", canNext);
        v.setOnClickPendingIntent(id(context, "play_button", "id"), broadcast(context, TOGGLE));
        v.setOnClickPendingIntent(prevId, broadcast(context, PREVIOUS));
        v.setOnClickPendingIntent(nextId, broadcast(context, NEXT));
        Intent open = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (open != null) v.setOnClickPendingIntent(root, PendingIntent.getActivity(context, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return v;
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        attach(context);
        WORK.execute(() -> refresh(context.getApplicationContext(), true));
    }

    @Override public void onReceive(Context context, Intent intent) {
        attach(context);
        if (LIKE.equals(intent.getAction())) {
            toggleLike(context);
            return;
        }
        int cmd = -1;
        long val = 0;
        String target = "", ctxUri = "";
        long seekAfter = -1;
        try {
            String action = intent.getAction();
            if (PREVIOUS.equals(action) || ACT_PREVIOUS.equals(action)) cmd = PREVIOUS_ACTION;
            else if (NEXT.equals(action) || ACT_NEXT.equals(action)) cmd = NEXT_ACTION;
            else if (TOGGLE.equals(action) || ACT_TOGGLE.equals(action)) cmd = playing ? PAUSE_ACTION : RESUME_ACTION;
            else if (ACT_PLAY.equals(action)) cmd = RESUME_ACTION;
            else if (ACT_PAUSE.equals(action)) cmd = PAUSE_ACTION;
            else if (ACT_SEEK.equals(action)) {
                val = longExtra(intent, "position_ms", longExtra(intent, "position", -1L));
                if (val >= 0) cmd = SEEK_ACTION;
            } else if (ACT_PLAY_URI.equals(action)) {
                target = strExtra(intent, "uri");
                ctxUri = strExtra(intent, "context");
                if (!target.isEmpty() || !ctxUri.isEmpty()) {
                    cmd = PLAY_ACTION;
                    if (intent.hasExtra("shuffle")) val = intent.getBooleanExtra("shuffle", false) ? 1 : 2;
                    seekAfter = longExtra(intent, "position_ms", -1L);
                }
            } else if (ACT_SHUFFLE.equals(action)) {
                cmd = SHUFFLE_ACTION;
                boolean en = intent.hasExtra("enabled") ? intent.getBooleanExtra("enabled", true)
                    : intent.hasExtra("shuffle") ? intent.getBooleanExtra("shuffle", true)
                    : intent.getIntExtra("mode", 1) != 0;
                val = en ? 1 : 0;
            } else if (ACT_REPEAT.equals(action)) {
                int mode = intent.getIntExtra("mode", 0);
                if (mode >= 0 && mode <= 2) { cmd = REPEAT_ACTION; val = mode; }
            } else if (ACT_QUEUE.equals(action)) {
                target = strExtra(intent, "uri");
                if (!target.isEmpty()) cmd = QUEUE_ACTION;
            }
        } catch (RuntimeException e) {
            Log.w("SpatchWidget", "Bad widget intent extras", e);
            return;
        }
        if (cmd < 0) {
            super.onReceive(context, intent);
            return;
        }
        final int fCmd = cmd;
        final long fVal = val, fSeek = seekAfter;
        final String fTarget = target, fCtx = ctxUri;
        if (ready || OfficialPlayback.enabled()) {
            if (fCmd == PLAY_ACTION && !fCtx.isEmpty() && !fTarget.isEmpty()) {
                WAKE.execute(() -> {
                    SpatchUi.playFrom(fCtx, fTarget);
                    if (fSeek >= 0) {
                        try { Thread.sleep(250); } catch (InterruptedException ignored) { return; }
                        SpatchUi.playerCommand(SEEK_ACTION, fSeek, "");
                    }
                });
            } else if (fCmd == PLAY_ACTION && fSeek >= 0) {
                WAKE.execute(() -> {
                    SpatchUi.playerCommand(PLAY_ACTION, fVal, fTarget.isEmpty() ? fCtx : fTarget);
                    try { Thread.sleep(250); } catch (InterruptedException ignored) { return; }
                    SpatchUi.playerCommand(SEEK_ACTION, fSeek, "");
                });
            } else {
                SpatchUi.widgetCommand(fCmd, fVal, fTarget.isEmpty() ? fCtx : fTarget);
            }
            return;
        }
        final PendingResult pending = goAsync();
        final Context appCtx = context.getApplicationContext();
        WAKE.execute(() -> {
            try {
                wakeAndCommand(appCtx, fCmd, fVal, fTarget, fCtx, fSeek);
            } finally {
                if (pending != null) pending.finish();
            }
        });
    }

    private static String strExtra(Intent intent, String key) {
        String v = intent.getStringExtra(key);
        return v == null ? "" : v.trim();
    }

    private static long longExtra(Intent intent, String key, long fallback) {
        if (!intent.hasExtra(key)) return fallback;
        Object raw = intent.getExtras() == null ? null : intent.getExtras().get(key);
        if (raw instanceof Number) return ((Number) raw).longValue();
        if (raw instanceof String) try { return Long.parseLong((String) raw); } catch (NumberFormatException ignored) {}
        return fallback;
    }

    private static synchronized void loadPersisted(Context context) {
        if (persistedLoaded) return;
        persistedLoaded = true;
        android.content.SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!title.isEmpty()) return;
        title = p.getString("title", "");
        artist = p.getString("artist", "");
        coverUrl = p.getString("cover_url", "");
        uri = p.getString("uri", "");
        trackContext = p.getString("context", "");
        positionMs = Math.max(0L, p.getLong("position", 0L));
        canNext = p.getBoolean("can_next", true);
        canPrevious = p.getBoolean("can_previous", true);
        playing = false;
        java.io.File file = new java.io.File(context.getFilesDir(), COVER_FILE);
        if (file.isFile()) {
            Bitmap disk = BitmapFactory.decodeFile(file.getAbsolutePath());
            if (disk != null) {
                colors(disk);
                squareCover = square(disk);
                cover = squareCover;
            }
        }
    }

    private static void savePersisted(Context context, Bitmap newCover) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("title", title)
            .putString("artist", artist)
            .putString("cover_url", coverUrl)
            .putString("uri", uri)
            .putString("context", trackContext)
            .putLong("position", positionMs)
            .putBoolean("can_next", canNext)
            .putBoolean("can_previous", canPrevious)
            .apply();
        if (newCover != null) {
            java.io.File file = new java.io.File(context.getFilesDir(), COVER_FILE);
            java.io.File part = new java.io.File(context.getFilesDir(), COVER_FILE + ".part");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(part)) {
                square(newCover).compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (java.io.IOException ignored) {
                part.delete();
                return;
            }
            if (!part.renameTo(file)) part.delete();
        }
    }

    private static long parsePos(String raw) {
        try { return Math.max(0L, Long.parseLong(raw)); }
        catch (NumberFormatException e) { return 0L; }
    }

    private static boolean loadCore(Context context) {
        try {
            java.lang.reflect.Method m = Class.forName("spatch.SpatchApp").getDeclaredMethod("load", Context.class);
            m.setAccessible(true);
            return Boolean.TRUE.equals(m.invoke(null, context));
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean wakeOrbitService(Context context) {
        Intent service = new Intent("spatch.orbit.action.BOOT").setClassName(context, "spatch.orbit.OrbitPlaybackService");
        if (context.getPackageManager().resolveService(service, 0) == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service);
            else context.startService(service);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static void wakeAndCommand(Context context, int cmd, long val, String target, String ctxUri, long seekAfter) {
        loadPersisted(context);
        boolean orbit = wakeOrbitService(context);
        if (!orbit) {
            // Ask Spotify's own MediaButtonReceiver to spin up playback in the background without opening an activity.
            if (cmd <= NEXT_ACTION) OfficialPlayback.sendMediaButton(context, context.getPackageName(), cmd);
            else OfficialPlayback.sendMediaButton(context, context.getPackageName(), RESUME_ACTION);
        }
        if (loadCore(context)) ready = true;
        if (!ready) return;
        long deadline = SystemClock.uptimeMillis() + (orbit ? 8000 : 6000);
        while (SystemClock.uptimeMillis() < deadline) {
            if (CoreBridge.hasTransport() && SpatchUi.connectNative()) break;
            try { Thread.sleep(150); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
        }
        if (!CoreBridge.hasTransport()) return;
        String[] s = SpatchUi.widgetState(-1);
        boolean isPlaying = s != null && Boolean.parseBoolean(s[6]);
        if (cmd == RESUME_ACTION && !isPlaying) {
            SpatchUi.playerCommand(RESUME_ACTION, 0, "");
            try { Thread.sleep(350); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            s = SpatchUi.widgetState(-1);
            isPlaying = s != null && Boolean.parseBoolean(s[6]);
            if (!isPlaying && !uri.isEmpty()) {
                boolean started = !trackContext.isEmpty() && trackContext.startsWith("spotify:")
                    ? SpatchUi.playFrom(trackContext, uri)
                    : SpatchUi.playerCommand(PLAY_ACTION, 0, uri);
                if (started && positionMs > 0) {
                    try { Thread.sleep(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
                    SpatchUi.playerCommand(SEEK_ACTION, positionMs, "");
                }
            }
        } else if (cmd == PLAY_ACTION) {
            boolean started = !ctxUri.isEmpty() && !target.isEmpty()
                ? SpatchUi.playFrom(ctxUri, target)
                : SpatchUi.playerCommand(PLAY_ACTION, val, target.isEmpty() ? ctxUri : target);
            if (started && seekAfter >= 0) {
                try { Thread.sleep(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
                SpatchUi.playerCommand(SEEK_ACTION, seekAfter, "");
            }
        } else if ((cmd == PREVIOUS_ACTION || cmd == NEXT_ACTION) && !isPlaying) {
            SpatchUi.playerCommand(cmd, 0, "");
        } else if (cmd != RESUME_ACTION && cmd != PREVIOUS_ACTION && cmd != NEXT_ACTION) {
            SpatchUi.playerCommand(cmd, val, target.isEmpty() ? ctxUri : target);
        }
        refresh(context, true);
    }
}
