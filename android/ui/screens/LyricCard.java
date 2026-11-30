package spatch;

import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.provider.MediaStore;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.widget.ImageView;

/**
 * Lyrics as a picture to share: the held line and the one after it, large, over the cover's colours, with the cover,
 * the song and the artist above. The card is saved to Pictures/Spatch (Android's own photo store, so no file sharing
 * setup is needed) and handed to the share sheet.
 */
final class LyricCard {
    static final int WIDTH = 1080, HEIGHT = 1350;

    private LyricCard() {}

    /** The most lines one card takes; past that the text would be too small to read in a story. */
    static final int MOST_LINES = 4;

    /**
     * Shows a card of up to `count` lines of `all`, starting at `from` (blank lines skipped), in a sheet with Share,
     * Copy, and a line more or fewer.
     */
    static void offer(SpatchUi ui, String[] all, int from, int count) {
        java.util.List<String> picked = new java.util.ArrayList<>();
        int next = from;
        for (; next < all.length && picked.size() < count; next++) if (!all[next].trim().isEmpty()) picked.add(all[next]);
        boolean more = false;
        for (int i = next; i < all.length && !more; i++) more = !all[i].trim().isEmpty();
        String[] lines = picked.toArray(new String[0]);
        String text = String.join("\n", lines).trim();
        if (text.isEmpty()) return;
        Bitmap card = draw(ui, lines, ui.title, ui.artist, ui.art(ui.image, 440));
        ImageView preview = new ImageView(ui.activity);
        preview.setImageBitmap(card);
        preview.setAdjustViewBounds(true);
        preview.setContentDescription("Lyrics card: " + text);
        preview.setPadding(ui.dp(40), ui.dp(4), ui.dp(40), ui.dp(8));
        preview.setOutlineProvider(null);
        ui.sheetExtra = preview;
        java.util.List<String> options = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();
        // Saving into the photo store without a permission needs Android 10; before that the lines can still be copied.
        if (android.os.Build.VERSION.SDK_INT >= 29) { options.add("Share as image"); actions.add(() -> share(ui, card, "lyrics")); }
        if (more && lines.length < MOST_LINES) { options.add("Add the next line"); actions.add(() -> ui.post(() -> offer(ui, all, from, lines.length + 1))); }
        if (lines.length > 1) { options.add("One line fewer"); actions.add(() -> ui.post(() -> offer(ui, all, from, lines.length - 1))); }
        options.add("Copy lines");
        actions.add(() -> {
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ui.activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            if (clipboard != null) clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Lyrics", text + "\n— " + ui.title + ", " + ui.artist));
            ui.toast("Lyrics copied");
        });
        ui.sheet("Share lyrics", ui.title, options.toArray(new String[0]), pick -> actions.get(pick).run());
    }

    static Bitmap draw(SpatchUi ui, String[] lines, String title, String artist, Bitmap cover) {
        Bitmap out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        int deep = SpatchUi.blend(0xff101014, ui.accent, .55f), light = SpatchUi.blend(0xff101014, ui.accent2, .75f);
        paint.setShader(new LinearGradient(0, 0, WIDTH, HEIGHT, light, deep, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, WIDTH, HEIGHT, paint);
        paint.setShader(null);
        // Two of the app's shapes, faint and oversized, keep the card from being a flat gradient.
        float[] cookie = SpatchUi.nativeGeometry("badge8"), flower = SpatchUi.nativeGeometry("morph6");
        paint.setColor(0x14ffffff);
        shape(c, paint, cookie, WIDTH * .92f, HEIGHT * .12f, 360f, 12f);
        shape(c, paint, flower, WIDTH * .06f, HEIGHT * .94f, 300f, -8f);
        float pad = 96f, art = 168f;
        RectF box = new RectF(pad, pad, pad + art, pad + art);
        paint.setColor(0xffffffff);
        if (cover != null) {
            Path clip = new Path();
            clip.addRoundRect(box, 28f, 28f, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            c.drawBitmap(cover, null, box, paint);
            c.restore();
        } else {
            paint.setColor(0x33ffffff);
            c.drawRoundRect(box, 28f, 28f, paint);
        }
        TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        words.setColor(0xffffffff);
        words.setFakeBoldText(true);
        words.setTextSize(54f);
        float textLeft = pad + art + 40f, textWidth = WIDTH - textLeft - pad;
        c.drawText(ellipsize(title, words, textWidth), textLeft, pad + 74f, words);
        words.setFakeBoldText(false);
        words.setTextSize(40f);
        words.setColor(0xccffffff);
        c.drawText(ellipsize(artist, words, textWidth), textLeft, pad + 132f, words);
        // The lyric itself, shrinking until it fits the space under the header. A blank line keeps separate lyric
        // lines apart from a single line that wraps.
        String text = String.join("\n\n", lines).trim();
        words.setColor(0xffffffff);
        words.setFakeBoldText(true);
        int width = (int) (WIDTH - 2 * pad);
        float top = pad + art + 120f, room = HEIGHT - top - 170f;
        StaticLayout layout = null;
        for (float size = 92f; size >= 44f; size -= 4f) {
            words.setTextSize(size);
            layout = StaticLayout.Builder.obtain(text, 0, text.length(), words, width).setLineSpacing(0f, 1.12f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
            if (layout.getHeight() <= room) break;
        }
        c.save();
        c.translate(pad, top + Math.max(0f, (room - layout.getHeight()) / 2f));
        layout.draw(c);
        c.restore();
        words.setFakeBoldText(true);
        words.setTextSize(34f);
        words.setColor(0x99ffffff);
        c.drawText("Spatch", pad, HEIGHT - pad, words);
        return out;
    }

    private static void shape(Canvas c, Paint paint, float[] points, float cx, float cy, float size, float turn) {
        if (points == null || points.length < 4) return;
        Path path = new Path();
        for (int i = 0; i + 1 < points.length; i += 2) {
            if (i == 0) path.moveTo(points[i] * size, points[i + 1] * size); else path.lineTo(points[i] * size, points[i + 1] * size);
        }
        path.close();
        c.save();
        c.translate(cx, cy);
        c.rotate(turn);
        c.drawPath(path, paint);
        c.restore();
    }

    private static String ellipsize(String text, TextPaint paint, float width) {
        return android.text.TextUtils.ellipsize(text == null ? "" : text, paint, width, android.text.TextUtils.TruncateAt.END).toString();
    }

    /**
     * Saves a card to Pictures/Spatch and opens the share sheet with it; the work runs off the main thread. `what`
     * names it in the file name and messages ("lyrics", "week"). Needs Android 10 or later.
     */
    static void share(SpatchUi ui, Bitmap card, String what) {
        ui.submit(SpatchUi.DATA, () -> {
            Uri saved = null;
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, "Spatch " + what + " " + System.currentTimeMillis() + ".png");
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Spatch");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
                android.content.ContentResolver resolver = ui.activity.getContentResolver();
                saved = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (saved == null) throw new java.io.IOException("No place to save the picture");
                try (java.io.OutputStream out = resolver.openOutputStream(saved)) {
                    if (out == null || !card.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new java.io.IOException("The picture could not be written");
                }
                values.clear();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                resolver.update(saved, values, null, null);
            } catch (Exception e) {
                android.util.Log.w("SpatchUi", "Saving the " + what + " card failed", e);
                // A half-written entry would otherwise sit in the gallery as a broken picture.
                if (saved != null) try { ui.activity.getContentResolver().delete(saved, null, null); } catch (RuntimeException ignored) {}
                ui.post(() -> ui.toast("Couldn’t save the " + what + " card"));
                return;
            }
            Uri picture = saved;
            ui.post(() -> {
                Intent send = new Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, picture)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    ui.activity.startActivity(Intent.createChooser(send, "Share " + what));
                } catch (RuntimeException e) {
                    ui.toast("Saved to Pictures/Spatch");
                }
            });
        });
    }
}
