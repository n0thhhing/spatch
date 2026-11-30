package spatch;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import spatch.ArtworkViews.Art;
import java.util.ArrayList;
import java.util.List;

/**
 * "Play your week": the play log's highlights as full-screen story cards that advance on their own. Tap the right
 * side for the next card and the left for the one before, hold to pause, Back or the close button to leave. Behind
 * the cards a large Material shape turns slowly and morphs into a new one with each card.
 */
final class WeekStory extends FrameLayout {
    private static final long CARD_MS = 5200;
    private final SpatchUi ui;
    private final List<View> cards = new ArrayList<>();
    private final FrameLayout stage;
    private final Backdrop backdrop;
    private final Segments segments;
    /** When the current card started (moved later by any pause) and when a hold began, on the uptime clock. */
    private long cardAt, heldAt;
    private int index = -1;
    private long downAt;
    /**
     * Times each card from the uptime clock rather than an animator, so the story still advances at its own pace when
     * the system's animation scale is turned down or off.
     */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (closed || heldAt != 0) return;
            float fill = (SystemClock.uptimeMillis() - cardAt) / (float) CARD_MS;
            segments.fill = Math.min(1f, fill);
            segments.invalidate();
            if (fill < 1f) postOnAnimation(this);
            else if (index < cards.size() - 1) show(index + 1, 1);
        }
    };
    private boolean closed;

    /** Opens the story over everything from `stats` (laid out as `nativePlayStats` returns it). */
    static void open(SpatchUi ui, String[] stats) {
        WeekStory story = new WeekStory(ui, stats);
        if (story.cards.isEmpty()) return;
        ui.addView(story, new FrameLayout.LayoutParams(-1, -1));
        ui.sheetClose = story::close;
        story.show(0, 1);
        if (ui.motion()) {
            story.setAlpha(0f);
            story.setScaleX(.94f);
            story.setScaleY(.94f);
            story.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(SpatchUi.EMPHASIZED).start();
        }
    }

    private WeekStory(SpatchUi ui, String[] s) {
        super(ui.activity);
        this.ui = ui;
        setElevation(ui.dp(24));
        setClickable(true);
        backdrop = new Backdrop();
        addView(backdrop, new LayoutParams(-1, -1));
        stage = new FrameLayout(ui.activity);
        addView(stage, new LayoutParams(-1, -1));
        segments = new Segments();
        LayoutParams barsAt = new LayoutParams(-1, ui.dp(4), Gravity.TOP);
        barsAt.setMargins(ui.dp(16), ui.inset.top + ui.dp(12), ui.dp(16), 0);
        addView(segments, barsAt);
        View close = ui.iconButton(ui.icon("close", () -> 0xffffffff), "Close", this::close);
        LayoutParams closeAt = new LayoutParams(ui.dp(48), ui.dp(48), Gravity.TOP | Gravity.END);
        closeAt.setMargins(0, ui.inset.top + ui.dp(24), ui.dp(8), 0);
        addView(close, closeAt);
        build(s);
        segments.count = cards.size();
    }

    private void build(String[] s) {
        if (s == null || s.length < 6 || "0".equals(s[3])) return;
        int minutes = Integer.parseInt(s[0]), plays = Integer.parseInt(s[1]), streak = Integer.parseInt(s[2]);
        cards.add(card("Your week,", "in music", "Tap to step through it", null));
        if (plays > 0) {
            TextView big = bigNumber(minutes);
            cards.add(card("You listened for", null, (minutes == 1 ? "minute" : "minutes") + " across " + plays + (plays == 1 ? " play" : " plays"), big));
        }
        int at = 4, songs = Integer.parseInt(s[at++]);
        if (songs > 0) {
            String title = s[at + 1], artist = s[at + 2], image = s[at + 3];
            int count = Integer.parseInt(s[at + 4]);
            Art cover = ui.artwork.new Art(Art.ROUNDED, false);
            cover.letter = SpatchUi.initial(title);
            cover.bind(image);
            Cookie frame = new Cookie(SpatchUi.nativeGeometry("badge8"));
            frame.addView(cover, new LayoutParams(-1, -1));
            LinearLayout box = column();
            box.addView(frame, new LinearLayout.LayoutParams(ui.dp(230), ui.dp(230)));
            box.addView(words(title, 34, true), wrap(ui.dp(26)));
            box.addView(words(artist + " · " + count + (count == 1 ? " play" : " plays"), 17, false), wrap(ui.dp(6)));
            cards.add(card("Your song on repeat", null, null, box));
        }
        at += songs * 5;
        int artists = at < s.length ? Integer.parseInt(s[at++]) : 0;
        if (artists > 0) {
            int count = Integer.parseInt(s[at + 1]);
            TextView name = words(s[at], 52, true);
            name.setMaxLines(3);
            cards.add(card("Your top artist", null, count + (count == 1 ? " play" : " plays") + " in the last four weeks", name));
        }
        at += artists * 2;
        if (at + 24 <= s.length) {
            int peak = 0;
            for (int h = 1; h < 24; h++) if (Integer.parseInt(s[at + h]) > Integer.parseInt(s[at + peak])) peak = h;
            String kind = peak < 5 ? "a night owl" : peak < 11 ? "an early bird" : peak < 17 ? "an afternoon listener" : peak < 21 ? "an evening listener" : "a night owl";
            String when = peak == 0 ? "midnight" : peak == 12 ? "noon" : (peak % 12) + (peak < 12 ? " AM" : " PM");
            cards.add(card("You're", kind, "Most of your listening lands around " + when, null));
        }
        if (streak > 1) cards.add(card(streak + " days", "in a row", "Play something tomorrow to keep it going", null));
        cards.add(card("That's your week", null, "See you next week", null));
    }

    private LinearLayout column() {
        LinearLayout box = ui.column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        return box;
    }

    private LinearLayout.LayoutParams wrap(int top) {
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-2, -2);
        at.topMargin = top;
        return at;
    }

    private TextView words(String text, int size, boolean bold) {
        TextView v = ui.text(text, size, () -> 0xffffffff, bold);
        v.setGravity(Gravity.CENTER);
        if (!bold) v.setAlpha(.85f);
        return v;
    }

    private TextView bigNumber(int to) {
        TextView v = words("0", 96, true);
        v.setTag(to);
        return v;
    }

    /** A card: a small lead-in, an optional headline, an optional middle (cover, number, name), and a note. */
    private View card(String lead, String headline, String note, View middle) {
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER);
        box.setPadding(ui.dp(32), ui.inset.top + ui.dp(64), ui.dp(32), ui.inset.bottom + ui.dp(48));
        box.addView(words(lead, middle == null && headline == null ? 44 : 22, middle == null && headline == null), wrap(0));
        if (headline != null) box.addView(words(headline, 48, true), wrap(ui.dp(4)));
        if (middle != null) box.addView(middle, wrap(ui.dp(18)));
        if (note != null) box.addView(words(note, 17, false), wrap(ui.dp(18)));
        return box;
    }

    private void show(int next, int direction) {
        if (closed) return;
        if (next >= cards.size()) { close(); return; }
        next = Math.max(0, next);
        View old = index >= 0 ? cards.get(index) : null;
        index = next;
        View card = cards.get(index);
        if (card.getParent() != null) ((FrameLayout) card.getParent()).removeView(card);
        stage.addView(card, new LayoutParams(-1, -1));
        boolean motion = ui.motion();
        if (old != null) {
            if (motion) old.animate().alpha(0f).translationY(-direction * ui.dp(24)).setDuration(220).withEndAction(() -> stage.removeView(old)).start();
            else stage.removeView(old);
        }
        if (motion) {
            card.setAlpha(0f);
            card.setTranslationY(direction * ui.dp(36));
            card.animate().alpha(1f).translationY(0f).setDuration(420).setInterpolator(SpatchUi.EMPHASIZED).start();
        }
        countUp(card);
        backdrop.morphTo(index);
        segments.at = index;
        segments.fill = 0f;
        segments.invalidate();
        removeCallbacks(tick);
        cardAt = SystemClock.uptimeMillis();
        heldAt = 0;
        postOnAnimation(tick);
    }

    /** Big numbers count up to their value as their card arrives. */
    private void countUp(View view) {
        if (view instanceof TextView && view.getTag() instanceof Integer) {
            TextView number = (TextView) view;
            int to = (Integer) view.getTag();
            if (!ui.motion()) { number.setText(String.valueOf(to)); return; }
            ValueAnimator count = ValueAnimator.ofInt(0, to);
            count.setDuration(Math.min(1400, 600 + to * 3L));
            count.setInterpolator(new android.view.animation.DecelerateInterpolator(2f));
            count.addUpdateListener(a -> number.setText(String.valueOf(a.getAnimatedValue())));
            count.start();
        } else if (view instanceof android.view.ViewGroup) {
            for (int i = 0; i < ((android.view.ViewGroup) view).getChildCount(); i++) countUp(((android.view.ViewGroup) view).getChildAt(i));
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        long now = SystemClock.uptimeMillis();
        if (a == MotionEvent.ACTION_DOWN) {
            downAt = heldAt = now;
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            // A hold pauses the card; letting go carries on from where it was.
            if (heldAt != 0) cardAt += now - heldAt;
            heldAt = 0;
            // A quick tap moves to the next card, or back on the left third.
            if (a == MotionEvent.ACTION_UP && now - downAt < 250) {
                ui.tick(this);
                if (e.getX() < getWidth() / 3f) show(index - 1, -1); else show(index + 1, 1);
            } else postOnAnimation(tick);
        }
        return true;
    }

    void close() {
        if (closed) return;
        closed = true;
        removeCallbacks(tick);
        if (ui.sheetClose != null) ui.sheetClose = null;
        backdrop.stop();
        if (ui.motion()) animate().alpha(0f).scaleX(.94f).scaleY(.94f).setDuration(220).withEndAction(() -> ui.removeView(this)).start();
        else ui.removeView(this);
    }

    /** Thin bars across the top, one per card: past ones full, the current one filling. */
    private final class Segments extends View {
        int count, at;
        float fill;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Segments() { super(ui.activity); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }

        @Override protected void onDraw(Canvas c) {
            if (count == 0) return;
            float gap = ui.dp(4), w = (getWidth() - gap * (count - 1)) / count, h = getHeight(), r = h / 2f;
            for (int i = 0; i < count; i++) {
                float x = i * (w + gap);
                paint.setColor(0x4dffffff);
                c.drawRoundRect(x, 0, x + w, h, r, r, paint);
                float f = i < at ? 1f : i == at ? fill : 0f;
                if (f > 0) {
                    paint.setColor(0xffffffff);
                    c.drawRoundRect(x, 0, x + Math.max(h, w * f), h, r, r, paint);
                }
            }
        }
    }

    /** Clips its child to a Material cookie, for the top song's cover. */
    private final class Cookie extends FrameLayout {
        private final float[] shape;
        private final Path path = new Path();

        Cookie(float[] shape) { super(ui.activity); this.shape = shape; setWillNotDraw(false); }

        @Override protected void dispatchDraw(Canvas c) {
            float r = Math.min(getWidth(), getHeight()) / 2f;
            path.rewind();
            for (int i = 0; shape != null && i + 1 < shape.length; i += 2) {
                float x = getWidth() / 2f + shape[i] * r, y = getHeight() / 2f + shape[i + 1] * r;
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            path.close();
            c.save();
            if (shape != null) c.clipPath(path);
            super.dispatchDraw(c);
            c.restore();
        }
    }

    /** A gradient in the palette's colours with one large shape turning in it, morphing to a new shape per card. */
    private final class Backdrop extends View {
        private final float[][] shapes;
        private final float[] radii = new float[144];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private Shader wash;
        private int washFor = -1;
        private int from, to;
        private float mix = 1f, turn;
        private long last;
        private boolean running = true;

        Backdrop() {
            super(ui.activity);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            List<float[]> found = new ArrayList<>();
            for (float[] g; (g = SpatchUi.nativeGeometry("morph" + found.size())) != null && g.length == 288; ) {
                float[] r = new float[144];
                for (int i = 0; i < 144; i++) r[i] = (float) Math.hypot(g[2 * i], g[2 * i + 1]);
                found.add(r);
            }
            shapes = found.toArray(new float[0][]);
        }

        void morphTo(int card) {
            if (shapes.length == 0) return;
            from = to;
            to = (card * 3 + 1) % shapes.length;
            mix = ui.motion() ? 0f : 1f;
            invalidate();
        }

        void stop() { running = false; }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { wash = null; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            // Alternate the palette's two colours card by card.
            int odd = Math.max(0, index) % 2;
            if (wash == null || washFor != odd) {
                int a = SpatchUi.blend(0xff0c0c12, odd == 0 ? ui.accent : ui.accent2, .62f);
                int b = SpatchUi.blend(0xff0c0c12, odd == 0 ? ui.accent2 : ui.accent, .3f);
                wash = new LinearGradient(0, 0, w, h, a, b, Shader.TileMode.CLAMP);
                washFor = odd;
            }
            paint.setShader(wash);
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            if (shapes.length == 0) return;
            long now = SystemClock.uptimeMillis();
            float dt = last == 0 ? .016f : Math.min(.05f, (now - last) / 1000f);
            last = now;
            boolean motion = ui.motion();
            if (motion) turn += dt * .18f;
            if (mix < 1f) mix = Math.min(1f, mix + dt / .7f);
            float e = mix * mix * (3f - 2f * mix), size = w * .58f, cx = w * .78f, cy = h * .26f;
            path.rewind();
            for (int i = 0; i < 144; i++) {
                float r = (shapes[from][i] + (shapes[to][i] - shapes[from][i]) * e) * size;
                double ang = i / 144.0 * Math.PI * 2 + turn;
                float x = cx + (float) Math.cos(ang) * r, y = cy + (float) Math.sin(ang) * r;
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            path.close();
            paint.setColor(0x1fffffff);
            c.drawPath(path, paint);
            // The story is on screen only briefly, so it can redraw every frame while it is open.
            if (running && motion && isShown()) postInvalidateOnAnimation();
        }
    }
}
