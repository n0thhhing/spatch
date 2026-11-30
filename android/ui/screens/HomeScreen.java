package spatch;

import spatch.ArtworkViews.Art;
import spatch.Controls.Bars;
import spatch.Controls.PlayButton;
import static spatch.PackedStrings.unpackStrings;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Home page with its recently played and library shelves. */
final class HomeScreen {
    private final SpatchUi ui;
    HomeScreen(SpatchUi ui) { this.ui = ui; }

    View homePage() {
        LinearLayout page = ui.column();
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        final String shapeKey = hour < 5 ? "badge4" : hour < 12 ? "badge8" : hour < 18 ? "badge6" : "button5";
        View greetBadge = new View(ui.activity) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();
            private final Runnable tick = () -> { invalidate(); scheduleTick(); };
            private void scheduleTick() {
                removeCallbacks(tick);
                if (!isAttachedToWindow() || getWindowVisibility() != VISIBLE) return;
                long now = System.currentTimeMillis();
                postDelayed(tick, Math.max(1000L, 60_000L - (now % 60_000L) + 50L));
            }
            @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); scheduleTick(); }
            @Override protected void onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow(); }
            @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(v); if (v == VISIBLE) { invalidate(); scheduleTick(); } else removeCallbacks(tick); }
            @Override protected void onDraw(Canvas c) {
                float w = getWidth(), h = getHeight(), s = Math.min(w, h), cx = w / 2f, cy = h / 2f;
                if (s <= 0) return;
                float[] pts = SpatchUi.GLYPHS.get(shapeKey);
                if (pts != null && pts.length >= 6) {
                    float r = s * .46f;
                    path.rewind();
                    for (int i = 0; i < pts.length; i += 2) {
                        float x = cx + pts[i] * r, y = cy + pts[i + 1] * r;
                        if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                    }
                    path.close();
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(SpatchUi.blend(ui.surfHi, ui.accent, ui.dark ? .34f : .24f));
                    c.drawPath(path, paint);
                }
                java.util.Calendar cal = java.util.Calendar.getInstance();
                float min = cal.get(java.util.Calendar.MINUTE);
                float hr = (cal.get(java.util.Calendar.HOUR) % 12) + min / 60f;
                double minA = Math.toRadians(min * 6f - 90f);
                double hrA = Math.toRadians(hr * 30f - 90f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setColor(ui.accent);
                paint.setStrokeWidth(Math.max(2f, s * 0.085f));
                c.drawLine(cx, cy, cx + (float) Math.cos(hrA) * s * 0.20f, cy + (float) Math.sin(hrA) * s * 0.20f, paint);
                paint.setStrokeWidth(Math.max(1.6f, s * 0.062f));
                c.drawLine(cx, cy, cx + (float) Math.cos(minA) * s * 0.29f, cy + (float) Math.sin(minA) * s * 0.29f, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, Math.max(1.8f, s * 0.065f), paint);
            }
        };
        ui.colored(greetBadge, greetBadge::invalidate);
        TextView h = ui.pageHeading(page, hour < 5 ? "Up late?" : hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening", false, greetBadge);
        final float[] greetSpin = {0f};
        Runnable spinGreet = () -> {
            ui.tick(greetBadge);
            greetSpin[0] += 360f;
            if (ui.motion()) {
                greetBadge.animate().cancel();
                greetBadge.setScaleX(1.16f);
                greetBadge.setScaleY(1.16f);
                greetBadge.animate().rotation(greetSpin[0]).scaleX(1f).scaleY(1f).setDuration(560)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.15f)).start();
            } else {
                greetBadge.setRotation(greetSpin[0] % 360f);
            }
        };
        greetBadge.setClickable(true);
        greetBadge.setFocusable(true);
        greetBadge.setContentDescription("Spin greeting icon");
        greetBadge.setOnClickListener(v -> spinGreet.run());
        h.setClickable(true);
        h.setOnClickListener(v -> spinGreet.run());
        // Expressive type: the first time Home appears the greeting swells from light to bold (variable fonts only).
        if (!greeted && ui.motion() && ui.pref("expressive_type", true) && h.getFontVariationSettings() != null) {
            greeted = true;
            android.animation.ValueAnimator swell = android.animation.ValueAnimator.ofInt(250, 720);
            swell.setDuration(900);
            swell.setStartDelay(120);
            swell.setInterpolator(SpatchUi.EMPHASIZED);
            swell.addUpdateListener(a -> h.setFontVariationSettings("'wght' " + a.getAnimatedValue() + ", 'ROND' 100"));
            h.setFontVariationSettings("'wght' 250, 'ROND' 100");
            swell.start();
        }
        TextView sub = ui.text("Here’s your music", 15, () -> ui.inkDim, false);
        sub.setPadding(0, 0, 0, ui.dp(16));
        page.addView(sub);

        FrameLayout hero = new FrameLayout(ui.activity);
        ui.bgRound(hero, 30, () -> ui.surf);
        hero.setClipToOutline(true);
        ui.heroArt = ui.artwork.new Art(Art.WIDE, false);
        ui.heroArt.crossfade = true;
        if (ui.motion()) { ui.heroArt.setScaleX(1.25f); ui.heroArt.setScaleY(1.25f); }
        hero.addView(ui.heroArt, new FrameLayout.LayoutParams(-1, -1));
        View scrim = new View(ui.activity);
        GradientDrawable scrimBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{ui.surf & 0x00ffffff, (ui.surf & 0x00ffffff) | 0xc8000000, ui.surf});
        scrim.setBackground(scrimBg);
        ui.colored(scrim, () -> scrimBg.setColors(new int[]{ui.surf & 0x00ffffff, (ui.surf & 0x00ffffff) | 0xc8000000, ui.surf}));
        hero.addView(scrim, new FrameLayout.LayoutParams(-1, ui.dp(130), Gravity.BOTTOM));
        if (ui.pref("hero_wave", false)) {
            ui.heroWave = new HeroWave();
            hero.addView(ui.heroWave, new FrameLayout.LayoutParams(-1, ui.dp(38), Gravity.BOTTOM));
        }
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(18), 0, ui.dp(84), ui.dp(16));
        ui.heroTitle = ui.text("", 26, () -> ui.ink, true);
        ui.heroArtist = ui.text("", 14, () -> ui.inkDim, false);
        ui.oneLine(ui.heroTitle); ui.oneLine(ui.heroArtist);
        words.addView(ui.heroTitle);
        words.addView(ui.heroArtist);
        hero.addView(words, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        // Play or pause right from the banner.
        PlayButton heroPlay = ui.controls.new PlayButton();
        heroPlay.set(ui.pending != null ? ui.pending : ui.playing);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(ui.dp(58), ui.dp(58), Gravity.BOTTOM | Gravity.END);
        hp.setMargins(0, 0, ui.dp(16), ui.dp(14));
        hero.addView(heroPlay, hp);
        View heroBar = new View(ui.activity) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Runnable pulse = this::invalidate;
            @Override protected void onDetachedFromWindow() { removeCallbacks(pulse); super.onDetachedFromWindow(); }
            @Override protected void onDraw(Canvas c) {
                if (ui.duration <= 0) return;
                float w = getWidth(), h = getHeight(), f = Math.max(0f, Math.min(1f, ui.shownProgress()));
                paint.setColor((ui.ink & 0x00ffffff) | 0x1a000000);
                c.drawRect(0, 0, w, h, paint);
                paint.setColor(ui.accent);
                c.drawRoundRect(0, 0, w * f, h, h / 2f, h / 2f, paint);
                if (ui.playing && getWindowVisibility() == VISIBLE) { removeCallbacks(pulse); postDelayed(pulse, 250); }
            }
        };
        ui.heroProgress = heroBar;
        ui.colored(heroBar, heroBar::invalidate);
        hero.addView(heroBar, new FrameLayout.LayoutParams(-1, ui.dp(3), Gravity.BOTTOM));
        ui.tappable(hero, "Open player", () -> ui.playerScreen.openPlayer(true));

        FrameLayout liked = new FrameLayout(ui.activity);
        GradientDrawable lg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{SpatchUi.blend(ui.surfHi, ui.accent2, .28f), SpatchUi.blend(ui.surfHi, ui.accent, .22f)});
        lg.setCornerRadius(ui.dp(26));
        liked.setBackground(lg);
        liked.setClipToOutline(true);
        ui.colored(liked, () -> lg.setColors(new int[]{SpatchUi.blend(ui.surfHi, ui.accent2, .28f), SpatchUi.blend(ui.surfHi, ui.accent, .22f)}));
        View likedDeco = new View(ui.activity) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();
            @Override protected void onDraw(Canvas c) {
                float w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) return;
                int tint = (ui.accent & 0x00ffffff) | 0x1c000000;
                float hs = h * 0.92f;
                c.save();
                c.translate(w - hs * 0.72f, -hs * 0.14f);
                c.rotate(14f, hs / 2f, hs / 2f);
                SpatchUi.drawGlyph(c, paint, path, "heart", tint, hs);
                c.restore();
                float ss = h * 0.46f;
                c.save();
                c.translate(w - hs * 1.28f, h - ss * 0.82f);
                c.rotate(-12f, ss / 2f, ss / 2f);
                SpatchUi.drawGlyph(c, paint, path, "sparkle", (ui.accent2 & 0x00ffffff) | 0x16000000, ss);
                c.restore();
            }
        };
        ui.colored(likedDeco, likedDeco::invalidate);
        liked.addView(likedDeco, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout likedRow = ui.row();
        likedRow.setPadding(ui.dp(14), ui.dp(12), ui.dp(16), ui.dp(12));
        FrameLayout badge = new FrameLayout(ui.activity);
        ui.bgRound(badge, 18, () -> (ui.ink & 0x00ffffff) | 0x26000000);
        View likedHeart = ui.icon("heart", () -> ui.ink);
        badge.addView(likedHeart, new FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));
        likedRow.addView(badge, ui.lp(ui.dp(44), ui.dp(44)));
        LinearLayout lw = ui.column();
        lw.setPadding(ui.dp(14), 0, 0, 0);
        TextView likedTitle = ui.text("Liked Songs", 17, () -> ui.ink, true);
        TextView likedSub = ui.text("Everything you’ve hearted", 13, () -> ui.inkDim, false);
        ui.oneLine(likedTitle); ui.oneLine(likedSub);
        lw.addView(likedTitle);
        lw.addView(likedSub);
        likedRow.addView(lw, ui.weight());
        liked.addView(likedRow, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
        ui.tappable(liked, "Open Liked Songs", () -> {
            if (ui.motion()) {
                likedHeart.animate().cancel();
                likedHeart.animate().scaleX(1.26f).scaleY(1.26f).setDuration(100)
                    .withEndAction(() -> likedHeart.animate().scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start())
                    .start();
            }
            ui.playlistScreen.openPlaylist(new MediaEntry("Liked Songs", "", "spotify:collection:tracks", "", 0));
        });

        if (ui.landscape()) {
            LinearLayout topRow = ui.row();
            topRow.addView(hero, new LinearLayout.LayoutParams(0, ui.dp(190), 1.45f));
            LinearLayout quickCol = ui.column();
            quickCol.addView(liked, new LinearLayout.LayoutParams(-1, 0, 1f));
            LinearLayout queueCard = ui.row();
            queueCard.setPadding(ui.dp(14), ui.dp(12), ui.dp(16), ui.dp(12));
            ui.bgRound(queueCard, 26, () -> ui.surfHi);
            FrameLayout qBadge = new FrameLayout(ui.activity);
            ui.bgRound(qBadge, 18, () -> (ui.ink & 0x00ffffff) | 0x1a000000);
            qBadge.addView(ui.icon("queue", () -> ui.ink), new FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));
            queueCard.addView(qBadge, ui.lp(ui.dp(44), ui.dp(44)));
            LinearLayout qw = ui.column();
            qw.setPadding(ui.dp(14), 0, 0, 0);
            TextView qTitle = ui.text("Up next", 17, () -> ui.ink, true);
            TextView qSub = ui.text(ui.upcoming.isEmpty() ? "Open your queue" : ui.upcoming.get(0).title, 13, () -> ui.inkDim, false);
            ui.oneLine(qTitle); ui.oneLine(qSub);
            qw.addView(qTitle);
            qw.addView(qSub);
            queueCard.addView(qw, ui.weight());
            ui.tappable(queueCard, "Open queue", ui.playerScreen::openQueue);
            LinearLayout.LayoutParams qcp = new LinearLayout.LayoutParams(-1, 0, 1f);
            qcp.topMargin = ui.dp(10);
            quickCol.addView(queueCard, qcp);
            LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(0, ui.dp(190), 1f);
            colParams.leftMargin = ui.dp(14);
            topRow.addView(quickCol, colParams);
            page.addView(topRow, ui.fill(ui.dp(190)));
        } else {
            page.addView(hero, ui.fill(ui.dp(200)));
            LinearLayout.LayoutParams likedParams = ui.fill(-2);
            likedParams.topMargin = ui.dp(12);
            page.addView(liked, likedParams);
        }

        boolean any = false, hidden = false;
        cascadeShelf = !cascaded && ui.motion() ? 0 : -1;
        if (!ui.pref("home_recent", true)) hidden = true;
        else if (!recent.isEmpty()) any |= shelf(page, "Recently played", recent, null);
        if (ui.pref("home_repeat", true)) any |= shelf(page, "On repeat", onRepeat, () -> ui.goFromLink(SpatchUi.STATS));
        if (ui.pref("home_now", true)) any |= shelf(page, "Around " + ProfileScreen.hourName(hour), aroundNow, null);
        // With the other listening shelves rather than up by Liked Songs.
        weekCard(page);
        for (int c = 0; c < SpatchUi.SECTIONS.length; c++) {
            final int category = c;
            if (!ui.pref("home_shelf_" + c, true)) { hidden = true; continue; }
            any |= shelf(page, SpatchUi.SECTIONS[c], ui.entries(c, 14), () -> { ui.filter = category; ui.goFromLink(SpatchUi.LIBRARY); });
        }
        if (any && cascadeShelf >= 0) cascaded = true;
        cascadeShelf = -1;
        if (!any && (!hidden || !ui.libraryReady)) {
            TextView note = ui.text(ui.libraryStatus, 14, () -> ui.inkDim, false);
            note.setPadding(ui.dp(4), ui.dp(24), 0, 0);
            page.addView(note);
            ui.libraryScreen.libraryRecoveryActions(page, false);
        }
        android.widget.ScrollView scroll = ui.scrolling(page);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
            ui.dockUi.scrollDock(y - oldY, y <= 0);
            slideHeroArt(y);
        });
        // The art rests off centre, so it needs placing once it has a size, before any scrolling.
        if (ui.heroArt != null) ui.heroArt.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> slideHeroArt(scroll.getScrollY()));
        return scroll;
    }

    /**
     * The hero's parallax: the enlarged art slides from its upper limit to its lower one over the whole time the card
     * takes to scroll off, and never past what it overhangs the card by, which would show a gap.
     */
    private void slideHeroArt(int scrolled) {
        if (!ui.motion() || ui.heroArt == null) return;
        View card = (View) ui.heroArt.getParent();
        if (card == null || card.getBottom() <= 0) return;
        float overhang = ui.heroArt.getHeight() * (ui.heroArt.getScaleY() - 1f) / 2f;
        float gone = Math.max(0f, Math.min(1f, scrolled / (float) card.getBottom()));
        ui.heroArt.setTranslationY(overhang * (2f * gone - 1f));
    }

    List<MediaEntry> recent = new ArrayList<>();
    /** Songs from the phone's play log heard at least twice in the last four weeks, most played first. */
    List<MediaEntry> onRepeat = new ArrayList<>();
    /** Songs from the play log usually played around this hour of the day. */
    List<MediaEntry> aroundNow = new ArrayList<>();
    /** The play log's summary as last read, for the week card. */
    private String[] weekStats;

    /** Drops everything shown from the play log, after it is cleared. */
    void forgetPlays() {
        onRepeat = new ArrayList<>();
        aroundNow = new ArrayList<>();
        weekStats = null;
    }

    /** Once there's a bit of listening this week, a card that plays the week as a story. */
    private void weekCard(LinearLayout page) {
        String[] s = weekStats;
        if (!ui.pref("home_week", true) || s == null || s.length < 6 || PlaylistScreen.parseInt(s[0]) < 10) return;
        LinearLayout card = ui.row();
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.dp(14), ui.dp(12), ui.dp(16), ui.dp(12));
        ui.bgRound(card, 26, () -> SpatchUi.blend(ui.surfHi, ui.accent2, .22f));
        View badge = ui.emptyBadge("sparkle", "badge8");
        card.addView(badge, ui.lp(ui.dp(44), ui.dp(44)));
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(14), 0, 0, 0);
        TextView title = ui.text("Your week so far", 17, () -> ui.ink, true);
        TextView sub = ui.text(s[0] + " minutes · tap to play it back", 13, () -> ui.inkDim, false);
        ui.oneLine(title); ui.oneLine(sub);
        words.addView(title);
        words.addView(sub);
        card.addView(words, ui.weight());
        card.addView(ui.icon("play", () -> ui.ink), ui.lp(ui.dp(22), ui.dp(22)));
        ui.tappable(card, "Play your week", () -> WeekStory.open(ui, s));
        LinearLayout.LayoutParams at = ui.fill(-2);
        at.topMargin = ui.dp(24);
        page.addView(card, at);
    }
    private long recentAt;
    private boolean loadingRecent;

    private static List<MediaEntry> repeatFromLog(String[] s) {
        List<MediaEntry> songs = new ArrayList<>();
        if (s == null || s.length < 5) return songs;
        for (int i = 0, at = 5, n = Math.min(PlaylistScreen.parseInt(s[4]), (s.length - 5) / 5); i < n; i++, at += 5) {
            if (PlaylistScreen.parseInt(s[at + 4]) >= 2) songs.add(new MediaEntry(s[at + 1], s[at + 2], s[at], s[at + 3], -1));
        }
        // A shelf of one or two looks like a mistake; wait until there's a pattern.
        return songs.size() >= 3 ? songs : new ArrayList<>();
    }

    void loadRecentIfStale() {
        long now = SystemClock.uptimeMillis();
        if (!ui.libraryReady || loadingRecent || (recentAt != 0 && now - recentAt < 60_000)) return;
        loadingRecent = true;
        boolean first = recentAt == 0 && recent.isEmpty();
        ui.submit(SpatchUi.PLAYLISTS, () -> {
            // Everything kept on the phone (last launch's recently played, and the play log's shelves) lands in one
            // rebuild; Spotify's fresh answer may bring a second. Each rebuild cut short whatever Home was animating.
            String[] saved = first ? unpackStrings(SpatchUi.nativeCached("recent")) : null;
            long wall = System.currentTimeMillis();
            String[] stats = unpackStrings(SpatchUi.nativePlayStats(wall, java.util.TimeZone.getDefault().getOffset(wall)));
            List<MediaEntry> repeat = repeatFromLog(stats);
            String[] hour = unpackStrings(SpatchUi.nativeAroundNow(wall, java.util.TimeZone.getDefault().getOffset(wall)));
            List<MediaEntry> usual = new ArrayList<>();
            for (int i = 0; hour != null && i + 4 < hour.length; i += 5) usual.add(new MediaEntry(hour[i + 1], hour[i + 2], hour[i], hour[i + 3], -1));
            // Like On repeat, a shelf of one or two looks like a mistake.
            if (usual.size() < 3) usual.clear();
            ui.post(() -> {
                boolean changed = false;
                if (saved != null && recent.isEmpty()) { recent = ui.entryList(saved); changed = !recent.isEmpty(); }
                boolean weekChanged = stats != null && stats.length > 0 && (weekStats == null || weekStats.length == 0 || !stats[0].equals(weekStats[0]));
                weekStats = stats;
                if (!repeat.equals(onRepeat) || !usual.equals(aroundNow) || weekChanged) {
                    onRepeat = repeat;
                    aroundNow = usual;
                    changed = true;
                }
                if (changed && (ui.tab == SpatchUi.HOME || ui.tab == SpatchUi.STATS) && ui.playlist == null && ui.sheetClose == null) ui.showPage();
            });
            byte[] freshBytes = SpatchUi.nativeRecent();
            if (freshBytes != null && freshBytes.length > 0) SpatchUi.nativeRemember("recent", freshBytes);
            List<MediaEntry> got = ui.entryList(unpackStrings(freshBytes));
            ui.post(() -> {
                loadingRecent = false;
                recentAt = SystemClock.uptimeMillis();
                if (got.isEmpty() || got.equals(recent)) return;
                recent = got;
                if ((ui.tab == SpatchUi.HOME || ui.tab == SpatchUi.STATS) && ui.playlist == null && ui.sheetClose == null) ui.showPage();
            });
        });
    }

    boolean shelf(LinearLayout page, String heading, List<MediaEntry> items, Runnable seeAll) {
        if (items.isEmpty()) return false;
        LinearLayout head = ui.row();
        head.setPadding(0, ui.dp(24), 0, ui.dp(10));
        head.addView(ui.text(heading, 22, () -> ui.ink, true), ui.weight());
        if (seeAll != null) {
            TextView all = ui.text("See all", 14, () -> ui.accent, true);
            ui.tappable(all, "See all " + heading, seeAll);
            head.addView(all);
        }
        page.addView(head, ui.fill(-2));
        HorizontalScrollView scroller = new HorizontalScrollView(ui.activity);
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout tiles = ui.row();
        int width = Math.max(120, Math.min(160, (ui.getResources().getConfiguration().screenWidthDp - 50) / 2));
        int tileIndex = 0;
        for (MediaEntry e : items) {
            LinearLayout tile = ui.column();
            // The first time Home shows its shelves, the covers rise and fade in a beat apart, shelf after shelf, in
            // step with the greeting's swell; only those on screen (the first four of a shelf) wait their turn.
            if (cascadeShelf >= 0 && tileIndex < 4) {
                tile.setAlpha(0f);
                tile.setTranslationY(ui.dp(22));
                tile.animate().alpha(1f).translationY(0f).setStartDelay(220L + cascadeShelf * 110L + tileIndex * 55L).setDuration(460)
                    .setInterpolator(new android.view.animation.PathInterpolator(.3f, 1.3f, .4f, 1f)).start();
            }
            tileIndex++;
            Art art = ui.artwork.new Art(e.category == 2 ? Art.CIRCLE : Art.ROUNDED, false);
            art.letter = SpatchUi.initial(e.title);
            art.heart = SpatchUi.liked(e.uri) && e.image.isEmpty();
            art.bind(e.image);
            FrameLayout cover = new FrameLayout(ui.activity);
            cover.addView(art, new FrameLayout.LayoutParams(-1, -1));
            // What's playing gets the little moving bars in a chip on its cover.
            if (ui.playingFrom(e.uri)) {
                FrameLayout chip = new FrameLayout(ui.activity);
                ui.bgRound(chip, 12, () -> (ui.bg & 0x00ffffff) | 0xcc000000);
                chip.addView(ui.controls.new Bars(), new FrameLayout.LayoutParams(ui.dp(16), ui.dp(14), Gravity.CENTER));
                FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(ui.dp(34), ui.dp(26), Gravity.BOTTOM | Gravity.END);
                cp.setMargins(0, 0, ui.dp(e.category == 2 ? 18 : 8), ui.dp(e.category == 2 ? 18 : 8));
                cover.addView(chip, cp);
            }
            int shelfDownload = ui.downloadsScreen.downloadState(e.uri);
            if (shelfDownload != 0) {
                FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(ui.dp(26), ui.dp(26), Gravity.BOTTOM | Gravity.START);
                hp.setMargins(ui.dp(8), 0, 0, ui.dp(8));
                cover.addView(ui.downloadsScreen.downloadChip(shelfDownload), hp);
            }
            tile.addView(cover, ui.lp(ui.dp(width), ui.dp(width)));
            TextView name = ui.text(e.title, 14, () -> ui.playingFrom(e.uri) ? ui.accent : ui.ink, true);
            ui.oneLine(name);
            name.setPadding(ui.dp(2), ui.dp(8), ui.dp(2), 0);
            tile.addView(name);
            if (!e.subtitle.isEmpty()) {
                TextView sub = ui.text(e.subtitle, 12, () -> ui.inkDim, false);
                ui.oneLine(sub);
                sub.setPadding(ui.dp(2), 0, ui.dp(2), 0);
                tile.addView(sub);
            }
            if (!e.uri.isEmpty()) ui.tappable(tile, e.title, () -> { ui.playlistScreen.captureFlight(art, e.image, e.category == 2); ui.open(e); });
            LinearLayout.LayoutParams p = ui.lp(ui.dp(width), -2);
            p.rightMargin = ui.dp(14);
            tiles.addView(tile, p);
        }
        scroller.addView(tiles);
        // Shelves run edge to edge, so cards scroll off the screen rather than being cut at the page margin.
        scroller.setClipToPadding(false);
        scroller.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        LinearLayout.LayoutParams sp = ui.fill(-2);
        sp.leftMargin = -ui.dp(18);
        sp.rightMargin = -ui.dp(18);
        page.addView(scroller, sp);
        if (cascadeShelf >= 0) cascadeShelf++;
        return true;
    }

    /**
     * The optional mini visualizer along the foot of the Home hero, in one of two styles. Wave is a single glowing
     * crest through the bass-weighted levels the player's ring reads from the core. Tides is three see-through waves,
     * the low notes at the back, the middle ones between and the high ones in front. Both rise from the bottom edge,
     * run down to nothing short of the card's rounded corners, behind the title; a shader draws them where GPU
     * effects are available, plain paths elsewhere. On pause they ease flat and then stop drawing; hidden, or under
     * the player, they don't draw at all.
     */
    private final class HeroWave extends View {
        private static final int WAVE_POINTS = 12, LAYERS = 3, TIDE_POINTS = 8; // end points stay on the bottom edge
        private final boolean tides = ui.prefs.getInt("hero_wave_style", 1) == 1;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final float[] targets = new float[WAVE_POINTS], shaped = new float[WAVE_POINTS];
        /** The eased heights: Wave's twelve, or Tides' eight for each layer one after another. */
        private final float[] levels = new float[LAYERS * TIDE_POINTS];
        private final float[] reach = {1f, .86f, .72f}, gain = {1f, 1.15f, 1.4f}; // high notes are quieter, so lifted
        private final float[] drift = {2.1f, -2.7f, 3.4f}; // radians a second; opposite ways, so the layers cross
        private final int[] alpha = {0x40, 0x66, 0xa6};
        private final String[][] uniforms = {{"backA", "backB"}, {"midA", "midB"}, {"frontA", "frontB"}};
        private android.graphics.Shader shader;
        private android.graphics.LinearGradient shade;
        private int shadeColor, shadeHeight;
        private long lastFrame;

        HeroWave() {
            super(ui.activity);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(ui.dp(1.5f));
            edge.setStrokeCap(Paint.Cap.ROUND);
            ui.colored(this, this::invalidate);
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == VISIBLE) { lastFrame = 0; invalidate(); }
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            long now = SystemClock.uptimeMillis();
            float dt = lastFrame == 0 ? .016f : Math.min(.05f, (now - lastFrame) / 1000f);
            lastFrame = now;
            boolean run = ui.playing && ui.motion();
            boolean audio = run && ui.pref("audio", true);
            if (audio) Audio.want();
            boolean live = audio && Audio.ready(ui.activity) && (Audio.level > 0 || Audio.BANDS[0] + Audio.BANDS[8] > 0);
            float t = now / 1000f;
            float peak = tides ? stepTides(run, live, t, dt) : stepWave(run, live, t, dt);
            if (peak < .004f) { lastFrame = 0; return; } // flat: nothing to draw, and no next frame asked for
            float left = ui.dp(14);
            if (!drawShader(c, left, w, h)) {
                if (tides) drawTides(c, left, w, h); else drawWave(c, left, w, h);
            }
            if (isShown() && getWindowVisibility() == VISIBLE && !ui.playerOpen) postInvalidateOnAnimation();
        }

        /** Rises quickly and falls gently, at the same pace at any frame rate. */
        private float ease(float from, float to, float dt) {
            return from + (to - from) * (1f - (float) Math.exp(-dt / (to > from ? .05f : .16f)));
        }

        private float stepWave(boolean run, boolean live, float t, float dt) {
            if (live) SpatchUi.nativeRing(WAVE_POINTS, 0, targets);
            float peak = 0f;
            for (int i = 0; i < WAVE_POINTS; i++) {
                // No audio to read: a slow swell that still reads as music, like the player's ring.
                float want = !run ? 0f : live
                    ? Math.min(1f, .1f + 1.1f * Math.max(0f, targets[i]))
                    : .5f + .24f * (float) Math.sin(t * 2.2f + i * .7f) + .14f * (float) Math.sin(t * 1.3f - i * .4f);
                levels[i] = ease(levels[i], want, dt);
                peak = Math.max(peak, levels[i]);
            }
            // Tapered to nothing at both ends, so the card's corners never cut the wave off.
            for (int i = 0; i < WAVE_POINTS; i++) {
                float across = Math.max(0f, (float) Math.sin(Math.PI * i / (WAVE_POINTS - 1)));
                shaped[i] = levels[i] * (float) Math.pow(across, .6) * .82f;
            }
            return peak;
        }

        private float stepTides(boolean run, boolean live, float t, float dt) {
            float peak = 0f;
            int share = Audio.BANDS.length / LAYERS, inner = TIDE_POINTS - 2;
            for (int k = 0; k < LAYERS; k++) {
                // How loud this layer's third of the spectrum is; with no audio to read, a slow breathing.
                float mean = 0f;
                if (live) {
                    for (int band = k * share; band < (k + 1) * share; band++) mean += Audio.BANDS[band];
                    mean /= share;
                }
                float energy = live ? Math.min(1f, .15f + gain[k] * mean + (k == 0 ? .25f * Audio.kick : 0f))
                    : .62f + .2f * (float) Math.sin(t * 1.3f + k * 2f);
                for (int i = 1; i <= inner; i++) {
                    float want = 0f;
                    if (run) {
                        // Crests that travel along the card: levels alone sit close together and read as flat stripes.
                        float swell = .55f + .45f * (float) Math.sin(t * drift[k] + i * 1.9f + k * 2.1f);
                        float detail = 0f;
                        if (live) {
                            int from = k * share + (i - 1) * share / inner, to = k * share + i * share / inner;
                            for (int band = from; band < to; band++) detail += Audio.BANDS[band];
                            detail = gain[k] * (detail / Math.max(1, to - from) - mean);
                        }
                        float round = (float) Math.sqrt(Math.sin(Math.PI * i / (TIDE_POINTS - 1)));
                        want = round * Math.max(.06f, Math.min(1f, energy * swell + 1.5f * detail));
                    }
                    int at = k * TIDE_POINTS + i;
                    levels[at] = ease(levels[at], want, dt);
                    peak = Math.max(peak, levels[at]);
                }
            }
            return peak;
        }

        /** False when GPU effects are off or unavailable, or the shader didn't compile: the caller draws paths. */
        private boolean drawShader(Canvas c, float left, float w, float h) {
            if (android.os.Build.VERSION.SDK_INT < 33 || !GpuFx.shaders(ui.prefs) || !c.isHardwareAccelerated()) return false;
            if (shader == null) shader = GpuFx.shader(tides ? "tides" : "spectrum");
            if (shader == null) return false;
            android.graphics.RuntimeShader rs = (android.graphics.RuntimeShader) shader;
            rs.setFloatUniform("rect", left, 0f, w - 2 * left, h);
            rs.setColorUniform("tint", ui.accent);
            if (tides) {
                rs.setFloatUniform("glowPx", ui.dp(3));
                for (int k = 0; k < LAYERS; k++) {
                    int at = k * TIDE_POINTS;
                    float tall = reach[k] * .84f; // room above the tallest crest for its glow to fade out
                    rs.setFloatUniform(uniforms[k][0], levels[at] * tall, levels[at + 1] * tall, levels[at + 2] * tall, levels[at + 3] * tall);
                    rs.setFloatUniform(uniforms[k][1], levels[at + 4] * tall, levels[at + 5] * tall, levels[at + 6] * tall, levels[at + 7] * tall);
                }
            } else {
                float[] v = shaped; // already short of the top, leaving the glow some room
                rs.setFloatUniform("params", WAVE_POINTS, .46f, .7f, ui.dp(4));
                rs.setFloatUniform("v0", v[0], v[1], v[2], v[3]);
                rs.setFloatUniform("v1", v[4], v[5], v[6], v[7]);
                rs.setFloatUniform("v2", v[8], v[9], v[10], v[11]);
                rs.setFloatUniform("v3", 0f, 0f, 0f, 0f);
            }
            fill.setShader(rs);
            c.drawRect(0, 0, w, h, fill);
            fill.setShader(null);
            return true;
        }

        private void drawTides(Canvas c, float left, float w, float h) {
            float step = (w - 2 * left) / (TIDE_POINTS - 1);
            for (int k = 0; k < LAYERS; k++) {
                // Leaning each layer a little keeps the crests of different layers from lining up.
                curve(levels, k * TIDE_POINTS, TIDE_POINTS, h * reach[k], left, step, (k - 1) * step * .3f, h);
                fill.setColor((ui.accent & 0x00ffffff) | alpha[k] << 24);
                c.drawPath(path, fill);
            }
        }

        private void drawWave(Canvas c, float left, float w, float h) {
            curve(shaped, 0, WAVE_POINTS, h, left, (w - 2 * left) / (WAVE_POINTS - 1), 0f, h);
            if (shade == null || shadeColor != ui.accent || shadeHeight != (int) h) {
                shadeColor = ui.accent;
                shadeHeight = (int) h;
                shade = new android.graphics.LinearGradient(0, 0, 0, h, (ui.accent & 0x00ffffff) | 0x80000000, (ui.accent & 0x00ffffff) | 0x14000000, android.graphics.Shader.TileMode.CLAMP);
            }
            fill.setColor(0xff000000);
            fill.setShader(shade);
            c.drawPath(path, fill);
            fill.setShader(null);
            edge.setColor((ui.accent & 0x00ffffff) | 0xb3000000);
            c.drawPath(path, edge); // left open along the bottom, so only the crest is outlined
        }

        /** Sets `path` to a Catmull-Rom curve through the levels, from the bottom edge and back to it. */
        private void curve(float[] v, int from, int count, float tall, float left, float step, float lean, float h) {
            int last = count - 1;
            path.rewind();
            path.moveTo(left, h);
            for (int i = 0; i < last; i++) {
                float x0 = left + step * i + (i == 0 ? 0 : lean), x1 = left + step * (i + 1) + (i + 1 == last ? 0 : lean);
                float y0 = h - v[from + i] * tall, y1 = h - v[from + i + 1] * tall;
                float before = h - v[from + Math.max(0, i - 1)] * tall, after = h - v[from + Math.min(last, i + 2)] * tall;
                float third = (x1 - x0) / 3f;
                path.cubicTo(x0 + third, Math.min(h, y0 + (y1 - before) / 6f), x1 - third, Math.min(h, y1 - (after - y0) / 6f), x1, y1);
            }
        }
    }

    /** Which shelf is being built while Home's first cascade is set up (-1 when it isn't), and whether it has run. */
    private int cascadeShelf = -1;
    private static boolean cascaded;

    /** Pages opened from another page (an album from a playlist...), so back retraces them. */
    private static boolean greeted;
}
