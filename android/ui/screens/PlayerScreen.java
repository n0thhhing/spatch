package spatch;

import spatch.ArtworkViews.Backdrop;
import spatch.ArtworkViews.Disc;
import spatch.ArtworkViews.Motes;
import spatch.Controls.Bars;
import spatch.Controls.PlayButton;
import spatch.Controls.VolumeBar;
import spatch.Controls.Wave;
import spatch.MediaEntry.Song;
import spatch.SpatchUi.Icon;
import spatch.SpatchUi.Option;
import spatch.SpatchUi.Row;
import spatch.SpatchUi.SleepRingView;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** The full-screen player, its lyrics and queue panels, sleep timer and like state. */
final class PlayerScreen {
    private final SpatchUi ui;
    final LyricsView lyrics;
    PlayerScreen(SpatchUi ui) { this.ui = ui; this.lyrics = new LyricsView(ui); }

    static final int PAUSE = 0, RESUME = 1, PREVIOUS = 2, NEXT = 3, SEEK = 4, SHUFFLE = 5, REPEAT = 6, PLAY = 7, SKIP_TO = 8, QUEUE_ADD = 9, QUEUE_NEXT = 13, SPEED = 14, CLEAR_QUEUE = 16;

    private String savedUri = "";
    private int savedRequest;

    private View moreButton;

    private ScrollView sideQueueScroll;

    private void marquee(TextView v) {
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        v.setMarqueeRepeatLimit(-1);
        v.setHorizontalFadingEdgeEnabled(true);
        v.setFadingEdgeLength(ui.dp(24));
        v.setSelected(true);
    }

    /** The player's more menu: what is not pinned to the bar, plus share and settings. */
    private void openPlayerMenu(View anchor) {
        LinearLayout menu = ui.column();
        menu.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        if (!ui.pref("bar_timer", false)) ui.menuAction(menu, SpatchUi.sleepAt > SystemClock.uptimeMillis() ? "Sleep timer (running)" : "Sleep timer", "timer", () -> { if (ui.accountMenu != null) ui.accountMenu.dismiss(); openSleepTimer(); });
        if (!ui.pref("bar_devices", false)) ui.menuAction(menu, "Play on another device", "devices", () -> { if (ui.accountMenu != null) ui.accountMenu.dismiss(); openDevices(); });
        ui.menuAction(menu, "Share", "share", () -> { if (ui.accountMenu != null) ui.accountMenu.dismiss(); share(); });
        ui.menuAction(menu, "Player settings", "settings", () -> { if (ui.accountMenu != null) ui.accountMenu.dismiss(); closePlayer(); ui.openSettings(true); });
        ui.dropMenu(anchor, 272, menu, 4);
    }

    private float sheetCornerRadius;

    private void setPlayerDepth(float open) {
        open = Math.max(0f, Math.min(1f, open));
        float scale = 1f - 0.05f * open;
        float alpha = 1f - 0.35f * open;
        if (ui.pageHost != null) {
            ui.pageHost.setScaleX(scale);
            ui.pageHost.setScaleY(scale);
            ui.pageHost.setAlpha(alpha);
        }
        if (ui.dock != null) {
            ui.dock.setScaleX(scale);
            ui.dock.setScaleY(scale);
            ui.dock.setAlpha(alpha);
        }
        if (ui.player != null) {
            float r = (open > 0.01f && open < 0.99f) ? ui.dp(28) * (1f - open) : 0f;
            if (Math.abs(r - sheetCornerRadius) > 0.5f) {
                sheetCornerRadius = r;
                ui.player.invalidateOutline();
            }
        }
    }

    void openPlayer(boolean animate) {
        if (ui.playerOpen) return;
        ui.playerOpen = true;
        buildPlayer();
        ui.addView(ui.player, new FrameLayout.LayoutParams(-1, -1));
        if (ui.pref("keep_on", true)) ui.activity.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui.refresh();
        if (animate && ui.motion()) {
            int h = ui.getHeight() > 0 ? ui.getHeight() : ui.dp(800);
            ui.player.setTranslationY(h);
            setPlayerDepth(0f);
            ui.player.animate().translationY(0).setDuration(440).setInterpolator(SpatchUi.EMPHASIZED)
                .setUpdateListener(a -> setPlayerDepth(1f - Math.min(1f, Math.max(0f, ui.player.getTranslationY() / Math.max(1, h)))))
                .withEndAction(() -> setPlayerDepth(1f))
                .start();
            // Backdrop first, then each row of the player rises into place a beat after the one above it.
            ui.backdrop.setAlpha(0f);
            ui.backdrop.animate().alpha(1f).setStartDelay(120).setDuration(500).start();
            ViewGroup col = (ViewGroup) ui.player.getChildAt(ui.player.getChildCount() - 1);
            for (int i = 0; i < col.getChildCount(); i++) {
                View row = col.getChildAt(i);
                row.setAlpha(0f);
                row.setTranslationY(ui.dp(28));
                row.animate().alpha(1f).translationY(0).setStartDelay(140 + i * 55L).setDuration(420).setInterpolator(SpatchUi.EMPHASIZED).start();
            }
        } else {
            setPlayerDepth(1f);
        }
    }

    void closePlayer() {
        if (!ui.playerOpen) return;
        DevLog.measured(ui.disc);
        ui.stopHeldSeek();
        if (ui.wave != null && ui.wave.preview >= 0) {
            float from = ui.shownProgress();
            ui.wave.cancelScrub();
            ui.animateProgress(from);
        }
        ui.playerOpen = false;
        // The play buttons' spin draws itself frame to frame only while the player is closed; restart it now.
        for (PlayButton b : ui.playButtons) b.invalidate();
        if (ui.playlistScreen.listFab != null) ui.playlistScreen.listFab.invalidate();
        ui.dockUi.setDockHidden(false);
        ui.activity.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController ic = ui.activity.getWindow().getInsetsController();
            if (ic != null) ic.show(android.view.WindowInsets.Type.statusBars());
        }
        View p = ui.player;
        if (ui.motion()) {
            int h = Math.max(1, ui.getHeight());
            p.animate().translationY(h).setDuration(300).setInterpolator(new android.view.animation.AccelerateInterpolator(1.3f))
                .setUpdateListener(a -> setPlayerDepth(1f - Math.min(1f, Math.max(0f, p.getTranslationY() / h))))
                .withEndAction(() -> { setPlayerDepth(0f); ui.removeView(p); })
                .start();
        } else {
            setPlayerDepth(0f);
            ui.removeView(p);
        }
        ui.player = null;
        ui.disc = null; ui.wave = null; ui.backdrop = null; ui.motes = null; ui.nextPill = null;
        ui.pTitle = ui.pArtist = ui.pSource = ui.pBadge = ui.pQuality = ui.pSpeed = null;
        ui.pLike = ui.pShuffle = ui.pRepeat = ui.pSparkle = null;
        ui.dockUi.pPlay = null;
        lyrics.clearPlayerBlock();
        ui.sideHost = null;
        ui.sideTabSelect = null;
        ui.sideTabManual = false;
        sideQueueScroll = null;
        ui.sideQueueOffset = 0;
        ui.nextKey = "";
        for (PlayButton b : ui.playButtons) b.invalidate();
        for (Bars b : ui.controls.attachedBars) b.invalidate();
        if (ui.heroWave != null) ui.heroWave.invalidate(); // it stops asking for frames while covered
        if (ui.mArt != null) ui.mArt.invalidate();
        // Screen edges that changed while the player was open (turning the phone, the status bar it hid coming back)
        // were held back; apply them once it has slid away, not whenever the slow background poll next runs, or the
        // page shows with the clock over its top.
        ui.postDelayed(ui::applyPendingInsets, ui.motion() ? 320 : 0);
    }

    static int sungUpTo(Lyrics l, int line, long now) {
        return LyricsView.sungUpTo(l, line, now);
    }

    // Optional idle chrome: the top bar, controls and Next-up pill fade out after a quiet spell while music plays.
    View[] idleViews = new View[0];
    boolean idleHidden, idleSwallow;
    private final Runnable idleHide = new Runnable() {
        @Override public void run() {
            if (ui.player == null || !ui.pref("idle_hide", false) || idleViews.length == 0) return;
            if (!ui.playing || queuePanel != null || lyricsPanel != null) { ui.player.postDelayed(this, 5000); return; }
            idleHidden = true;
            for (View v : idleViews) v.animate().alpha(0f).setDuration(ui.motion() ? 400 : 0).start();
        }
    };

    private void idleTouched() {
        if (ui.player == null) return;
        ui.player.removeCallbacks(idleHide);
        if (!ui.pref("idle_hide", false) || idleViews.length == 0) return;
        if (idleHidden) {
            idleHidden = false;
            for (View v : idleViews) v.animate().alpha(1f).setDuration(ui.motion() ? 200 : 0).start();
        }
        ui.player.postDelayed(idleHide, 5000);
    }

    /** The player's columns, padded clear of the screen's edges by `fitInsets`. */
    private LinearLayout playerCol, playerSide;

    /**
     * Pads the player clear of the screen's edges. Called when it is built, and again when the edges change while it
     * is open (turning the phone), since the rest of the screen only rebuilds once the player closes.
     */
    void fitInsets(android.graphics.Rect inset) {
        if (playerCol == null) return;
        if (playerSide != null) {
            // The status bar this screen hides takes no room. Sideways margins are even on both sides, so the layout is
            // the same whichever way the phone is turned, or by choice only beside the camera, or nowhere. The old
            // full-width switch is the starting point for anyone who had set it.
            int margins = ui.prefs.getInt("player_side_margins", ui.pref("player_full_width", false) ? 2 : 0);
            int even = Math.max(inset.left, inset.right);
            int left = margins == 0 ? even : margins == 1 ? inset.left : 0;
            int right = margins == 0 ? even : margins == 1 ? inset.right : 0;
            // Height is scarce sideways, and the gesture handle sits in the middle, clear of the controls: keep only a
            // little of the bottom inset so the cover and the lyrics get the rest.
            int below = Math.max(ui.dp(6), inset.bottom - ui.dp(24));
            playerCol.setPadding(ui.dp(18) + left, ui.dp(2), ui.dp(10), below);
            playerSide.setPadding(ui.dp(10), ui.dp(6), ui.dp(18) + right, below);
        } else {
            playerCol.setPadding(ui.dp(18) + inset.left, ui.dp(10) + Math.max(inset.top, ui.dp(28)), ui.dp(18) + inset.right, ui.dp(2) + inset.bottom);
        }
    }

    private void buildPlayer() {
        idleHidden = false;
        ui.player = new FrameLayout(ui.activity) {
            @Override public boolean dispatchTouchEvent(MotionEvent e) {
                // A touch while the chrome is hidden only brings it back; it must not press an invisible button.
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { idleSwallow = idleHidden; idleTouched(); }
                if (idleSwallow) { if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) idleSwallow = false; return true; }
                return super.dispatchTouchEvent(e);
            }
        };
        ui.player.setClickable(true);
        sheetCornerRadius = 0f;
        ui.player.setClipToOutline(true);
        ui.player.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                int r = Math.round(sheetCornerRadius);
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight() + r, r);
            }
        });
        ui.backdrop = ui.artwork.new Backdrop();
        ui.player.addView(ui.backdrop, new FrameLayout.LayoutParams(-1, -1));
        ui.motes = ui.pref("motes", true) ? ui.artwork.new Motes() : null;
        if (ui.motes != null) ui.player.addView(ui.motes, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = ui.column();
        boolean land = ui.landscape();
        LinearLayout sideColumn = null;
        if (land) {
            // Hide the status bar in landscape player for extra vertical room.
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController ic = ui.activity.getWindow().getInsetsController();
                if (ic != null) {
                    ic.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    ic.hide(android.view.WindowInsets.Type.statusBars());
                }
            }
            // Cover, title and controls on the left; the lyrics, with the top buttons above them, take the right.
            LinearLayout split = ui.row();
            split.addView(col, new LinearLayout.LayoutParams(0, -1, 1f));
            sideColumn = ui.column();
            split.addView(sideColumn, new LinearLayout.LayoutParams(0, -1, 1.15f));
            ui.player.addView(split, new FrameLayout.LayoutParams(-1, -1));
        } else {
            // Upright again (turned back with the player open): the status bar the landscape player hid comes back
            // now, or pages built meanwhile would lay out with no room for it and it would later cover their tops.
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController ic = ui.activity.getWindow().getInsetsController();
                if (ic != null) ic.show(android.view.WindowInsets.Type.statusBars());
            }
            ui.player.addView(col, new FrameLayout.LayoutParams(-1, -1));
        }
        playerCol = col;
        playerSide = sideColumn;
        fitInsets(ui.latestInsets());

        LinearLayout top = ui.row();
        top.addView(ui.iconButton(ui.icon("down", () -> ui.ink), "Close player", ui::back), ui.lp(ui.dp(48), ui.dp(48)));
        LinearLayout from = ui.column();
        TextView cap = ui.text("PLAYING FROM", 11, () -> ui.inkDim, true);
        cap.setLetterSpacing(.12f);
        cap.setGravity(Gravity.CENTER);
        from.addView(cap, ui.fill(-2));
        ui.pSource = ui.text("", 15, () -> ui.ink, true);
        ui.pSource.setGravity(Gravity.CENTER);
        ui.oneLine(ui.pSource);
        from.addView(ui.pSource, ui.fill(-2));
        top.addView(from, ui.weight());
        // The timer icon carries a small badge with the minutes left while a sleep timer runs.
        FrameLayout timerBox = new FrameLayout(ui.activity);
        timerBox.setClipChildren(false);
        timerBox.addView(ui.iconButton(ui.icon("timer", () -> SpatchUi.sleepAt > SystemClock.uptimeMillis() ? ui.accent : ui.ink), "Sleep timer", this::openSleepTimer), new FrameLayout.LayoutParams(-1, -1));
        TextView left = ui.text("", 10, () -> ui.onAccent, true);
        left.setGravity(Gravity.CENTER);
        left.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        ui.bgRound(left, 8, () -> ui.accent);
        timerBox.addView(left, new FrameLayout.LayoutParams(-2, ui.dp(16), Gravity.BOTTOM | Gravity.END));
        sleepBadge = new Runnable() {
            @Override public void run() {
                left.removeCallbacks(this);
                long ms = SpatchUi.sleepAt - SystemClock.uptimeMillis();
                left.setVisibility(ms > 0 ? View.VISIBLE : View.GONE);
                SpatchUi.recolorView(timerBox);
                if (moreButton != null) SpatchUi.recolorView(moreButton);
                if (ms <= 0) return;
                left.setText(Math.max(1, (ms + 59_999) / 60_000) + "m");
                left.postDelayed(this, 15_000);
            }
        };
        sleepBadge.run();
        // Playback speed, for podcasts: a small chip that opens the choices.
        ui.pSpeed = ui.text("1×", 13, () -> ui.ink, true);
        ui.pSpeed.setGravity(Gravity.CENTER);
        ui.pSpeed.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        ui.bgRound(ui.pSpeed, 16, () -> ui.surfHi);
        ui.tappable(ui.pSpeed, "Playback speed", this::openSpeed);
        ui.pSpeed.setVisibility(View.GONE);
        LinearLayout.LayoutParams speedParams = ui.lp(-2, ui.dp(32));
        speedParams.rightMargin = ui.dp(6);
        top.addView(ui.pSpeed, speedParams);
        // The bar keeps only what is used every song; the rest lives in the more menu unless pinned back in settings.
        if (ui.pref("bar_timer", false)) top.addView(timerBox, ui.lp(ui.dp(48), ui.dp(48)));
        if (ui.pref("bar_devices", false)) top.addView(ui.iconButton(ui.icon("devices", () -> ui.ink), "Play on another device", this::openDevices), ui.lp(ui.dp(48), ui.dp(48)));
        if (ui.pref("bar_lyrics", true) && !land) top.addView(ui.iconButton(ui.icon("note", () -> ui.ink), "Lyrics", this::openLyrics), ui.lp(ui.dp(48), ui.dp(48)));
        if (ui.pref("bar_queue", true)) top.addView(ui.iconButton(ui.icon("queue", () -> ui.ink), "Up next", this::openQueue), ui.lp(ui.dp(48), ui.dp(48)));
        View[] more = new View[1];
        more[0] = ui.iconButton(ui.icon("more", () -> SpatchUi.sleepAt > SystemClock.uptimeMillis() ? ui.accent : ui.ink), "More", () -> openPlayerMenu(more[0]));
        moreButton = more[0];
        top.addView(more[0], ui.lp(ui.dp(48), ui.dp(48)));
        (land ? sideColumn : col).addView(top, ui.fill(-2));

        ui.disc = ui.artwork.new Disc();
        LinearLayout.LayoutParams discParams = new LinearLayout.LayoutParams(-1, 0, 1);
        // Upright, the cover reaches past the column's side padding (see fitInsets) to nearly the screen's width.
        if (!land) discParams.leftMargin = discParams.rightMargin = -ui.dp(18);
        col.addView(ui.disc, discParams);
        // The visualizer's glow reaches past the disc's own square; let every container up to the player draw it whole.
        View discView = ui.disc;
        ui.disc.post(() -> {
            for (android.view.ViewParent up = discView.getParent(); up instanceof ViewGroup && up != ui; up = up.getParent()) {
                ((ViewGroup) up).setClipChildren(false);
                ((ViewGroup) up).setClipToPadding(false);
            }
        });
        gestures(ui.disc);
        lyrics.attachPlayerBlock(col, land);

        LinearLayout titleRow = ui.row();
        LinearLayout words = ui.column();
        ui.pTitle = ui.text("", land ? 22 : 28, () -> ui.ink, true);
        marquee(ui.pTitle);
        ui.pTitle.setOnLongClickListener(v -> share());
        // The title opens the song's album, the artist line its artist, as in Spotify's player.
        ui.pTitle.setOnClickListener(v -> openFromPlayer(ui.albumUri, ui.album, ui.artist));
        words.addView(ui.pTitle, ui.fill(-2));
        LinearLayout byline = ui.row();
        ui.pBadge = ui.text("E", 11, ui.bg, true);
        ui.pBadge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = ui.round(ui.inkDim, 4);
        ui.pBadge.setBackground(badgeBg);
        ui.colored(ui.pBadge, () -> { ui.pBadge.setTextColor(ui.bg); badgeBg.setColor(ui.inkDim); });
        LinearLayout.LayoutParams bp = ui.lp(ui.dp(17), ui.dp(17));
        bp.rightMargin = ui.dp(7);
        byline.addView(ui.pBadge, bp);
        ui.pArtist = ui.text("", 17, () -> ui.inkDim, false);
        ui.pArtist.setOnClickListener(v -> openFromPlayer(ui.artistUri, ui.artist, "Artist"));
        ui.oneLine(ui.pArtist);
        byline.addView(ui.pArtist, ui.weight());
        LinearLayout.LayoutParams byp = ui.fill(-2);
        byp.topMargin = ui.dp(4);
        words.addView(byline, byp);
        // What Spotify says is playing. The line always keeps its space, so the layout never shifts when it arrives.
        ui.pQuality = ui.text("", 12, () -> ui.accent, true);
        ui.pQuality.setLetterSpacing(.04f);
        ui.pQuality.setSingleLine(true);
        ui.pQuality.setText(" ");
        ui.pQuality.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams qp = ui.lp(-2, -2);
        qp.topMargin = ui.dp(6);
        if (!land && ui.pref("player_quality", true)) words.addView(ui.pQuality, qp);
        titleRow.addView(words, ui.weight());
        ui.pLike = ui.new Icon("heart-outline", ui.ink);
        ui.colored(ui.pLike, () -> {
            boolean isLiked = Boolean.TRUE.equals(ui.saved);
            ui.pLike.symbol = isLiked ? "heart" : "heart-outline";
            ui.pLike.color = isLiked ? ui.accent : ui.ink;
            ui.pLike.invalidate();
        });
        if (ui.pref("player_heart", true)) titleRow.addView(ui.iconButton(ui.pLike, "Save to Liked Songs", .90f, this::toggleSaved), ui.lp(ui.dp(52), ui.dp(52)));
        col.addView(titleRow, ui.fill(-2));

        ui.wave = ui.controls.new Wave();
        LinearLayout.LayoutParams wp = ui.fill(ui.dp(land ? 44 : 62));
        wp.topMargin = ui.dp(land ? 2 : 6);
        wp.leftMargin = -ui.dp(10);
        wp.rightMargin = -ui.dp(10);
        col.addView(ui.wave, wp);
        LinearLayout controls = ui.row();
        controls.setGravity(Gravity.CENTER);
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        ui.pShuffle = ui.new Icon("shuffle", ui.inkDim);
        ui.colored(ui.pShuffle, () -> { ui.pShuffle.color = ui.shuffle ? ui.accent : ui.inkDim; ui.pShuffle.invalidate(); });
        ui.pRepeat = ui.new Icon("repeat", ui.inkDim);
        ui.colored(ui.pRepeat, () -> { ui.pRepeat.symbol = ui.repeat == 2 ? "repeat-one" : "repeat"; ui.pRepeat.color = ui.repeat != 0 ? ui.accent : ui.inkDim; ui.pRepeat.invalidate(); });
        // Smart Shuffle shows as a small sparkle on the shuffle icon.
        FrameLayout shuffleBox = new FrameLayout(ui.activity);
        shuffleBox.addView(ui.iconButton(ui.pShuffle, "Shuffle: off, on or Smart Shuffle", .90f, this::toggleShuffle), new FrameLayout.LayoutParams(-1, -1));
        ui.pSparkle = ui.new Icon("sparkle", ui.accent);
        ui.colored(ui.pSparkle, () -> { ui.pSparkle.color = ui.accent; ui.smartMark(ui.pShuffle, ui.pSparkle, ui.shuffle && ui.smartShuffle); ui.pSparkle.invalidate(); });
        shuffleBox.addView(ui.pSparkle, new FrameLayout.LayoutParams(ui.dp(11), ui.dp(11), Gravity.CENTER));
        boolean modes = ui.pref("player_modes", true);
        if (modes) controls.addView(shuffleBox, ui.lp(ui.dp(land ? 44 : 52), ui.dp(land ? 44 : 52)));
        View prevBtn = skip(holdToSeek(ui.iconButton(ui.icon("previous", () -> ui.ink), "Previous, hold to rewind", () -> {}), false), false);
        prevBtn.setOnClickListener(v -> { nudge(prevBtn, false); ui.previousTrack(); });
        controls.addView(prevBtn, ui.lp(ui.dp(land ? 48 : 60), ui.dp(land ? 48 : 60)));
        ui.dockUi.pPlay = ui.controls.new PlayButton();
        controls.addView(ui.dockUi.pPlay, ui.lp(ui.dp(land ? 66 : 86), ui.dp(land ? 66 : 86)));
        View nextBtn = skip(holdToSeek(ui.iconButton(ui.icon("next", () -> ui.ink), "Next, hold to fast forward", () -> {}), true), true);
        nextBtn.setOnClickListener(v -> { nudge(nextBtn, true); ui.command(NEXT, 0, ""); });
        controls.addView(nextBtn, ui.lp(ui.dp(land ? 48 : 60), ui.dp(land ? 48 : 60)));
        if (modes) controls.addView(ui.iconButton(ui.pRepeat, "Repeat", .90f, this::cycleRepeat), ui.lp(ui.dp(land ? 44 : 52), ui.dp(land ? 44 : 52)));
        col.addView(controls, ui.fill(-2));

        ui.nextPill = ui.row();
        ui.nextPill.setPadding(ui.dp(6), ui.dp(6), ui.dp(16), ui.dp(6));
        ui.bgRound(ui.nextPill, 24, () -> (ui.ink & 0x00ffffff) | 0x1a000000);
        LinearLayout.LayoutParams np = ui.fill(-2);
        np.topMargin = ui.dp(12);
        if (!land && ui.pref("player_next", true)) col.addView(ui.nextPill, np);
        ui.tappable(ui.nextPill, "Up next", this::openQueue);
        List<View> hide = new ArrayList<>();
        if (ui.pref("idle_hide_top", true)) hide.add(top);
        if (ui.pref("idle_hide_title", false)) hide.add(titleRow);
        if (ui.pref("idle_hide_wave", false)) hide.add(ui.wave);
        if (ui.pref("idle_hide_controls", true)) hide.add(controls);
        if (!land && ui.pref("player_next", true) && ui.pref("idle_hide_next", true)) hide.add(ui.nextPill);
        idleViews = hide.toArray(new View[0]);
        idleTouched();
        if (land) {
            ui.sideTabManual = false;
            ui.sideTab = (queuePinned() || ui.uri.isEmpty() || ui.uri.equals(ui.noLyricsUri)) ? 1 : 0;
            Controls.SlidingTabs tabContainer = ui.controls.new SlidingTabs(
                new String[]{ "Lyrics", "Up next" }, ui.sideTab, 3, 18, 13, true,
                () -> (ui.ink & 0x00ffffff) | 0x16000000, () -> ui.inkDim, null,
                pick -> {
                    // Choosing Up next holds the panel there, across songs and restarts, until Lyrics is tapped.
                    ui.prefs.edit().putBoolean("side_queue_pinned", pick == 1).apply();
                    ui.sideTabManual = true;
                    if (ui.sideTab == pick) return;
                    if (ui.sideTabSelect != null) ui.sideTabSelect.accept(pick, true);
                }
            );
            ui.sideTabSelect = (target, animate) -> {
                if (ui.sideTab == target && !animate) return;
                int prev = ui.sideTab;
                ui.sideTab = target;
                tabContainer.select(target, animate);
                loadSidePanel(animate, prev != target ? (target > prev ? 1 : -1) : 0);
            };
            LinearLayout.LayoutParams tp = ui.lp(-1, ui.dp(36));
            tp.topMargin = ui.dp(2);
            tp.bottomMargin = ui.dp(6);
            sideColumn.addView(tabContainer, tp);

            FrameLayout host = new FrameLayout(ui.activity);
            sideColumn.addView(host, new LinearLayout.LayoutParams(-1, 0, 1));
            ui.sideHost = host;
            loadSidePanel(false, 0);
        } else {
            ui.sideTabSelect = null;
        }
    }

    boolean queuePinned() {
        return ui.pref("side_queue_pinned", false);
    }

    /** Landscape: fills the right panel with synced lyrics or the interactive Up next queue. */
    void loadSidePanel(boolean cascade) { loadSidePanel(cascade, 0); }

    void loadSidePanel(boolean cascade, int slideDir) {
        FrameLayout host = ui.sideHost;
        if (host == null) return;
        if (sideQueueScroll != null) ui.sideQueueOffset = sideQueueScroll.getScrollY();
        sideQueueScroll = null;
        host.removeAllViews();
        if (ui.sideTab == 1) {
            ScrollView scroll = sideQueueScroll = new ScrollView(ui.activity);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.setVerticalFadingEdgeEnabled(true);
            scroll.setFadingEdgeLength(ui.dp(56));
            LinearLayout tracks = ui.column();
            tracks.setPadding(0, ui.dp(4), 0, ui.dp(24));
            fillQueueList(tracks, cascade, false, ui.sideQueueOffset);
            scroll.addView(tracks, new ScrollView.LayoutParams(-1, -2));
            host.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
            SpatchUi.keepScroll(scroll, ui.sideQueueOffset);
        } else if (!ui.uri.isEmpty()) {
            String trackUri = ui.uri;
            lyrics.fillLyrics(host, () -> ui.sideHost == host && ui.sideTab == 0 && ui.player != null, ui.uri.substring(ui.uri.lastIndexOf(':') + 1), () -> {
                if (trackUri.equals(ui.uri)) ui.noLyricsUri = trackUri;
                if (!ui.sideTabManual && ui.sideHost == host && ui.sideTab == 0 && ui.sideTabSelect != null) ui.sideTabSelect.accept(1, true);
            });
        }
        if (slideDir != 0 && ui.motion() && host.getChildCount() > 0) {
            View child = host.getChildAt(0);
            child.setAlpha(0f);
            child.setTranslationX(slideDir * ui.dp(24));
            child.animate().alpha(1f).translationX(0f).setDuration(240).setInterpolator(SpatchUi.EMPHASIZED).start();
        }
    }

    /** Tap skips; holding the button jumps ten seconds at a time until it is released. */
    View skip(View button, boolean next) {
        button.setBackground(new SkipHighlightDrawable(next));
        // Previous also restarts the song, which Spotify allows even when skipping back isn't, so only Next dims.
        if (!next) return button;
        ui.skipButtons.put(button, true);
        boolean allowed = next ? ui.canNext : ui.canPrevious;
        button.setEnabled(allowed);
        button.setAlpha(allowed ? 1f : .35f);
        return button;
    }

    private final class SkipHighlightDrawable extends android.graphics.drawable.Drawable {
        private final boolean forward;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private android.animation.ValueAnimator anim;
        private boolean pressed, showing;
        private float alpha, scale = 0.76f, cachedSide = -1f;

        SkipHighlightDrawable(boolean forward) {
            this.forward = forward;
        }

        void show(boolean want) {
            if (want == showing) return;
            showing = want;
            if (anim != null) anim.cancel();
            if (!ui.motion()) {
                alpha = want ? 1f : 0f;
                scale = 1f;
                invalidateSelf();
                return;
            }
            float startA = alpha, endA = want ? 1f : 0f;
            float startS = want ? (alpha <= 0.05f ? 0.76f : Math.min(scale, 1f)) : scale;
            float endS = want ? 1f : 1.14f;
            anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(want ? 180 : 260);
            anim.setInterpolator(want ? new android.view.animation.OvershootInterpolator(1.3f) : new android.view.animation.DecelerateInterpolator(1.5f));
            anim.addUpdateListener(a -> {
                float t = (float) a.getAnimatedValue();
                alpha = Math.max(0f, Math.min(1f, startA + (endA - startA) * Math.min(1f, t * (want ? 1.5f : 1f))));
                scale = startS + (endS - startS) * t;
                invalidateSelf();
            });
            anim.start();
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean nowPressed = false;
            for (int s : state) if (s == android.R.attr.state_pressed) { nowPressed = true; break; }
            if (nowPressed == pressed) return false;
            pressed = nowPressed;
            show(pressed);
            return true;
        }

        @Override public void draw(Canvas canvas) {
            if (alpha <= 0.01f) return;
            android.graphics.Rect b = getBounds();
            float side = Math.min(b.width(), b.height());
            if (side <= 0) return;
            if (side != cachedSide) {
                cachedSide = side;
                float radius = side * 0.52f;
                float dir = forward ? 1f : -1f;
                path.rewind();
                // The lobed back, from the lower corner round to the upper one.
                for (int i = 0; i <= 48; i++) {
                    double a = Math.PI * (2.0 / 3.0 + i / 72.0);
                    float r = radius * (0.84f + 0.16f * (float) Math.cos(3.0 * a));
                    float x = dir * (float) Math.cos(a) * r;
                    float y = (float) Math.sin(a) * r;
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                // The front draws in from both corners to a rounded point.
                float fx = dir * radius;
                path.cubicTo(fx * -.24f, radius * -1.016f, fx * .30f, radius * -.66f, fx * .74f, radius * -.34f);
                path.cubicTo(fx * 1.03f, radius * -.13f, fx * 1.03f, radius * .13f, fx * .74f, radius * .34f);
                path.cubicTo(fx * .30f, radius * .66f, fx * -.24f, radius * 1.016f, fx * -.5f, radius * .866f);
                path.close();
            }
            paint.setColor((ui.ink & 0x00ffffff) | (Math.round(0x2c * alpha) << 24));
            canvas.save();
            canvas.translate(b.exactCenterX(), b.exactCenterY());
            canvas.scale(scale, scale);
            canvas.drawPath(path, paint);
            canvas.restore();
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    void nudge(View button, boolean forward) {
        if (!ui.motion() || button == null) return;
        android.graphics.drawable.Drawable bg = button.getBackground();
        SkipHighlightDrawable hl = bg instanceof SkipHighlightDrawable ? (SkipHighlightDrawable) bg : null;
        if (hl != null) hl.show(true);
        button.animate().cancel();
        button.animate().translationX(ui.dp(forward ? 4 : -4)).setDuration(90)
            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f))
            .withEndAction(() -> button.animate().translationX(0f).setDuration(300)
                .setInterpolator(new android.view.animation.OvershootInterpolator(2.0f))
                .withEndAction(() -> { if (hl != null && !button.isPressed()) hl.show(false); })
                .start())
            .start();
    }

    private View holdToSeek(View button, boolean forward) {
        boolean[] held = new boolean[1];
        Runnable[] step = new Runnable[1];
        step[0] = () -> {
            if (!held[0] || ui.duration <= 0 || !button.isAttachedToWindow()) return;
            nudge(button, forward);
            long jump = new long[]{5_000, 10_000, 30_000}[Math.max(0, Math.min(2, ui.prefs.getInt("seek_step", 1)))];
            long target = Math.max(0, Math.min(ui.duration - 1500, ui.playhead() + (forward ? jump : -jump)));
            ui.setPosition(target);
            ui.command(SEEK, target, "");
            ui.tick(button);
            button.postDelayed(step[0], 480);
        };
        button.setOnLongClickListener(v -> {
            ui.stopHeldSeek();
            held[0] = true;
            ui.holdingSeek = true;
            ui.cancelHeldSeek = () -> { held[0] = false; button.removeCallbacks(step[0]); };
            step[0].run();
            ui.invalidateProgress();
            return true;
        });
        // iconButton installs its own touch listener for the press animation; wrap it so releasing still ends the hold.
        button.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN && ui.motion()) v.animate().scaleX(.90f).scaleY(.90f).setDuration(90).start();
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    if (held[0]) ui.stopHeldSeek();
                    if (ui.motion()) v.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
                }
                return false;
            }
        });
        return button;
    }

    /** On the disc: pull down to close, flick sideways to skip, double tap to play or pause. */
    private void gestures(View v) {
        float[] start = new float[2];
        boolean[] drag = new boolean[1], menuOpened = new boolean[1];
        android.view.VelocityTracker[] tracker = new android.view.VelocityTracker[1];
        v.setContentDescription("Artwork, hold for song options");
        v.setOnLongClickListener(view -> {
            if (ui.uri.isEmpty()) return false;
            menuOpened[0] = true;
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            ui.currentSongActions();
            return true;
        });
        android.view.GestureDetector taps = new android.view.GestureDetector(ui.activity, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public void onLongPress(MotionEvent e) { if (!drag[0]) v.performLongClick(); }
            @Override public boolean onDoubleTap(MotionEvent e) { if (ui.pref("double_tap", true)) togglePlay(); return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || !ui.pref("swipe_skip", true) || Math.abs(b.getX() - a.getX()) < ui.dp(60) || Math.abs(b.getX() - a.getX()) < Math.abs(b.getY() - a.getY())) return false;
                if (b.getX() < a.getX()) ui.command(NEXT, 0, ""); else ui.previousTrack();
                return true;
            }
        });
        v.setOnTouchListener((view, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) menuOpened[0] = false;
            if (menuOpened[0]) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) taps.onTouchEvent(e);
                return true;
            }
            if (ui.player != null && ui.motion()) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        start[0] = e.getRawX(); start[1] = e.getRawY(); drag[0] = false;
                        if (tracker[0] != null) tracker[0].recycle();
                        tracker[0] = android.view.VelocityTracker.obtain();
                        tracker[0].addMovement(e);
                        break;
                    case MotionEvent.ACTION_MOVE: {
                        if (tracker[0] != null) tracker[0].addMovement(e);
                        float dy = e.getRawY() - start[1], dx = e.getRawX() - start[0];
                        if (!drag[0] && dy > ui.dp(16) && dy > Math.abs(dx) * 1.4f) {
                            drag[0] = true;
                            view.getParent().requestDisallowInterceptTouchEvent(true);
                            MotionEvent cancel = MotionEvent.obtain(e);
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            taps.onTouchEvent(cancel);
                            cancel.recycle();
                        }
                        if (drag[0]) {
                            float ty = Math.max(0, dy) * .8f;
                            ui.player.setTranslationY(ty);
                            setPlayerDepth(1f - Math.min(1f, ty / Math.max(1, ui.getHeight())));
                            return true;
                        }
                        break;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        float vy = 0f;
                        if (tracker[0] != null) {
                            tracker[0].addMovement(e);
                            tracker[0].computeCurrentVelocity(1000);
                            vy = tracker[0].getYVelocity();
                            tracker[0].recycle();
                            tracker[0] = null;
                        }
                        if (drag[0]) {
                            drag[0] = false;
                            if (e.getActionMasked() == MotionEvent.ACTION_UP && (e.getRawY() - start[1] > ui.dp(140) || vy > ui.dp(650))) ui.back();
                            else ui.player.animate().translationY(0).setDuration(300).setInterpolator(new android.view.animation.OvershootInterpolator(.8f))
                                .setUpdateListener(a -> setPlayerDepth(1f - Math.min(1f, Math.max(0f, ui.player.getTranslationY() / Math.max(1, ui.getHeight())))))
                                .withEndAction(() -> setPlayerDepth(1f))
                                .start();
                            return true;
                        }
                        break;
                }
            }
            taps.onTouchEvent(e);
            return true;
        });
    }

    private long pendingSeq;
    private Runnable pendingTimeout, pendingSettle;

    void togglePlay() {
        if (ui.uri.isEmpty()) return;
        boolean current = ui.pending != null ? ui.pending : ui.playing;
        boolean want = !current;
        long seq = ++pendingSeq;
        if (pendingTimeout != null) ui.removeCallbacks(pendingTimeout);
        if (pendingSettle != null) ui.removeCallbacks(pendingSettle);
        ui.pending = want;
        ui.pendingUntil = SystemClock.uptimeMillis() + 450;
        ui.refresh();
        pendingSettle = () -> {
            if (pendingSeq == seq && ui.pending != null && ui.pending == ui.playing) {
                ui.pending = null;
                ui.refresh();
            }
        };
        ui.postDelayed(pendingSettle, 460);
        ui.submit(SpatchUi.COMMANDS, () -> {
            boolean ok = SpatchUi.playerCommand(want ? RESUME : PAUSE, 0, "");
            ui.post(() -> {
                if (pendingSeq != seq) return;
                if (!ok) {
                    if (pendingSettle != null) ui.removeCallbacks(pendingSettle);
                    ui.pending = null;
                    ui.refresh();
                } else {
                    pendingTimeout = () -> { if (pendingSeq == seq && ui.pending != null) { ui.pending = null; ui.refresh(); } };
                    ui.postDelayed(pendingTimeout, 2500);
                }
            });
        });
    }

    static boolean isPlaylistLink(String u) {
        return u.startsWith("spotify:playlist:") || (u.startsWith("spotify:user:") && u.contains(":playlist:"));
    }

    /** Off → Shuffle → Smart Shuffle (playlists only) → Off, as Spotify's own shuffle button cycles. */
    private void toggleShuffle() {
        boolean before = ui.shuffle, beforeSmart = ui.smartShuffle;
        int mode = !ui.shuffle ? 1 : !ui.smartShuffle && isPlaylistLink(ui.context) ? 2 : 0;
        boolean want = mode > 0;
        ui.shuffle = want;
        ui.smartShuffle = mode == 2;
        ui.refresh();
        String list = ui.context;
        ui.submit(SpatchUi.COMMANDS, () -> {
            boolean ok = SpatchUi.playerCommand(SHUFFLE, want ? 1 : 0, "");
            if (ok && isPlaylistLink(list)) {
                String error = SpatchUi.nativeSetShuffleMode(list, mode);
                if (error != null && !error.isEmpty()) android.util.Log.w("SpatchUi", "Shuffle mode: " + error);
            }
            if (!ok) ui.post(() -> {
                if (ui.shuffle == want) { ui.shuffle = before; ui.smartShuffle = beforeSmart; ui.refresh(); }
                if (ui.isAttachedToWindow()) ui.toast(SpatchUi.playbackFailure());
            });
        });
    }

    private void cycleRepeat() {
        int before = ui.repeat, want = (before + 1) % 3;
        ui.repeat = want;
        ui.refresh();
        ui.submit(SpatchUi.COMMANDS, () -> {
            if (!SpatchUi.playerCommand(REPEAT, want, "")) ui.post(() -> {
                if (ui.repeat == want) { ui.repeat = before; ui.refresh(); }
                if (ui.isAttachedToWindow()) ui.toast(SpatchUi.playbackFailure());
            });
        });
    }

    FrameLayout queuePanel;
    private ScrollView queueScroll;

    void closeQueue() {
        if (queuePanel != null) ui.removeView(queuePanel);
        queuePanel = null;
        queueScroll = null;
    }

    FrameLayout lyricsPanel;

    void closeLyrics() {
        lyrics.close();
        lyricsPanel = null;
    }

    void openLyrics() {
        lyricsPanel = lyrics.open();
    }

    void setLyricsDrifting(boolean playing) {
        lyrics.drifting(playing);
    }

    /** Rotation is opt-in: off locks portrait while on unlocks full landscape rotation. */
    void applyRotation() {
        int orientation = ui.pref("rotate", false)
            ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        // Spotify's main activity overrides setRequestedOrientation to do nothing (only its page-property observer may
        // turn the screen), so a plain call was ignored and the app always rotated. Its own route, r(int), reaches the
        // real one (refs/notes/symbols.md, 9.2.0.2053); anywhere else, the plain call works.
        if ("com.spotify.music.SpotifyMainActivity".equals(ui.activity.getClass().getName())) {
            try {
                java.lang.reflect.Method own = ui.activity.getClass().getMethod("S_SpotifyMainActivity.setOrientation", int.class);
                own.invoke(ui.activity, orientation);
                return;
            } catch (ReflectiveOperationException | RuntimeException e) {
                android.util.Log.w("SpatchUi", "Couldn't set the orientation through Spotify's own route", e);
            }
        }
        ui.activity.setRequestedOrientation(orientation);
    }

    void openQueue() {
        ui.hideKeyboard();
        if (queuePanel == null) {
            queuePanel = new FrameLayout(ui.activity);
            queuePanel.setClickable(true);
            ui.addView(queuePanel, new FrameLayout.LayoutParams(-1, -1));
            queueFresh = true;
        }
        renderQueue();
    }

    private boolean queueFresh, queueDragging;

    void renderQueue() {
        if (queuePanel == null || queueDragging) return;
        int offset = queueScroll == null ? 0 : queueScroll.getScrollY();
        queuePanel.removeAllViews();
        queuePanel.setBackgroundColor(ui.bg);
        LinearLayout body = ui.column();
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(ui.dp(18), ui.inset.top, ui.dp(18), ui.inset.bottom);
        LinearLayout header = ui.row();
        header.addView(ui.iconButton(ui.icon("back", () -> ui.ink), "Close queue", this::closeQueue), ui.lp(ui.dp(48), ui.dp(48)));
        header.addView(ui.text("Queue", 30, () -> ui.ink, true), ui.weight());
        // Spotify's Clear queue: only the songs you added go; the list keeps playing on.
        boolean mine = false;
        for (MediaEntry e : ui.upcoming) mine |= e.queued;
        if (mine) {
            TextView clear = ui.chip("Clear queue", () -> ui.ink, () -> ui.surfHi, 18);
            ui.tappable(clear, "Clear the songs you queued", () -> ui.submit(SpatchUi.COMMANDS, () -> {
                boolean done = SpatchUi.playerCommand(CLEAR_QUEUE, 0, "");
                ui.post(() -> ui.toast(done ? "Queue cleared" : "Couldn’t clear the queue"));
            }));
            header.addView(clear, ui.lp(-2, ui.dp(38)));
        }
        body.addView(header, ui.fill(ui.dp(64)));
        queueScroll = new ScrollView(ui.activity);
        queueScroll.setVerticalScrollBarEnabled(false);
        queueScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        queueScroll.setClipChildren(false);
        queueScroll.setClipToPadding(false);
        queueScroll.setVerticalFadingEdgeEnabled(true); // rows melt into the top and bottom
        queueScroll.setFadingEdgeLength(ui.dp(56));
        // The list sits in a frame that clips, reaching out to the screen's sides: a lifted row's shadow and tilt
        // still have room sideways, but rows never draw over the header or the status bar above.
        queueScroll.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        LinearLayout tracks = ui.column();
        tracks.setClipChildren(false);
        tracks.setClipToPadding(false);
        tracks.setPadding(0, ui.dp(12), 0, ui.dp(24));
        fillQueueList(tracks, queueFresh, true, offset);
        queueScroll.addView(tracks, new ScrollView.LayoutParams(-1, -2));
        queueFresh = false;
        FrameLayout frame = new FrameLayout(ui.activity);
        frame.addView(queueScroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams frameAt = new LinearLayout.LayoutParams(-1, 0, 1);
        frameAt.leftMargin = frameAt.rightMargin = -ui.dp(18);
        body.addView(frame, frameAt);
        queuePanel.addView(body, new FrameLayout.LayoutParams(-1, -1));
        SpatchUi.keepScroll(queueScroll, offset);
    }

    private void fillQueueList(LinearLayout tracks, boolean cascade, boolean showNowPlaying, int offset) {
        if (showNowPlaying) {
            tracks.addView(ui.text("Now playing", 14, () -> ui.accent, true), ui.fill(-2));
            tracks.addView(ui.text(ui.title.isEmpty() ? "Nothing playing" : ui.title, 22, () -> ui.ink, true), ui.fill(-2));
            tracks.addView(ui.text(ui.artist, 14, () -> ui.inkDim, false), ui.fill(-2));
        }
        tracks.addView(ui.text(ui.source.isEmpty() ? "Up next" : "Next from " + ui.source, showNowPlaying ? 16 : 14, () -> ui.accent, true), ui.fill(ui.dp(showNowPlaying ? 48 : 36)));
        // A long queue built in one go stalls the tab switch. Only the rows that can be seen (down to where the list
        // was scrolled) are made now; the rest follow a few per frame once the slide has finished.
        int first = Math.min(ui.upcoming.size(), 10 + offset / ui.dp(66));
        addQueueRows(tracks, ui.upcoming, 0, first, cascade);
        if (first < ui.upcoming.size()) addQueueRowsLater(tracks, ui.upcoming, first, 280);
        if (ui.upcoming.isEmpty()) tracks.addView(ui.emptyState("queue", "badge4", "Nothing queued after this", "Add songs from any list with Add to queue"), ui.fill(-2));
    }

    private void addQueueRows(LinearLayout tracks, java.util.List<MediaEntry> list, int from, int to, boolean cascade) {
        for (int i = from; i < to; i++) {
            final int index = i;
            MediaEntry entry = list.get(i);
            LinearLayout line = entry.editable ? new QueueRow(tracks, index, entry) : ui.row();
            Row song = ui.new Row();
            song.onMore = () -> queueActions(index, entry);
            song.bind(entry);
            song.setOnClickListener(v -> ui.command(SKIP_TO, index, entry.queueKey));
            line.addView(song, ui.weight());
            // Editable rows lift on a long press instead (QueueRow): a press and release there opens these same options.
            if (!entry.editable) song.setOnLongClickListener(v -> { queueActions(index, entry); return true; });
            tracks.addView(line, ui.fill(-2));
            if (cascade && ui.motion() && i < 12) { // the first rows cascade in when the queue opens
                line.setAlpha(0f);
                line.setTranslationY(ui.dp(18));
                line.animate().alpha(1f).translationY(0).setStartDelay(60L + i * 30L).setDuration(380).setInterpolator(new android.view.animation.PathInterpolator(.38f, 1.21f, .22f, 1f)).start();
            }
        }
    }

    private void addQueueRowsLater(LinearLayout tracks, java.util.List<MediaEntry> list, int from, long delay) {
        tracks.postDelayed(() -> {
            if (!tracks.isAttachedToWindow()) return; // a newer queue or another tab has replaced this list
            int to = Math.min(list.size(), from + 4);
            addQueueRows(tracks, list, from, to, false);
            if (to < list.size()) addQueueRowsLater(tracks, list, to, 16);
        }, delay);
    }

    /**
     * A song you queued yourself. Swipe it sideways and it slides off while the rows below close the gap. Hold it and it
     * lifts (a shadow and a slight tilt); drag it and the rows it passes slide out of its way, and letting go moves it
     * there. Hold and let go without moving opens its options. It intercepts the touch only once one of these starts,
     * so taps still play the song.
     */
    private final class QueueRow extends LinearLayout {
        private static final int NONE = 0, SWIPE = 1, LIFTED = 2, DRAG = 3;
        private final LinearLayout tracks;
        private final int index;
        private final MediaEntry entry;
        private float startX, startY;
        private int mode, target;
        private final int slop = android.view.ViewConfiguration.get(ui.activity).getScaledTouchSlop();
        private final Runnable lift = this::lift;

        QueueRow(LinearLayout tracks, int index, MediaEntry entry) {
            super(ui.activity);
            this.tracks = tracks;
            this.index = index;
            this.entry = entry;
            setGravity(Gravity.CENTER_VERTICAL);
        }

        @Override public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    startX = e.getRawX();
                    startY = e.getRawY();
                    mode = NONE;
                    postDelayed(lift, 300);
                    return false;
                case android.view.MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - startX, dy = e.getRawY() - startY;
                    if (mode == LIFTED) {
                        mode = DRAG;
                        startY = e.getRawY();
                        return true;
                    }
                    if (mode == NONE && Math.abs(dx) > slop * 0.7f && Math.abs(dx) > Math.abs(dy)) {
                        removeCallbacks(lift);
                        mode = SWIPE;
                        queueDragging = true;
                        if (getChildCount() > 0) getChildAt(0).setPressed(false);
                        getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    if (mode == NONE && Math.abs(dy) > slop * 1.5f) removeCallbacks(lift); // the list is scrolling
                    return false;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    removeCallbacks(lift);
                    if (mode == LIFTED) { drop(false); return true; } // a long press without a drag: the options
                    return false;
            }
            return false;
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            int action = e.getActionMasked();
            if (mode == SWIPE) {
                float dx = e.getRawX() - startX;
                if (action == android.view.MotionEvent.ACTION_MOVE) {
                    setTranslationX(dx);
                    setAlpha(1f - Math.min(1f, Math.abs(dx) / Math.max(ui.dp(160), getWidth() * 0.55f)));
                } else if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                    float threshold = Math.max(ui.dp(72), getWidth() * 0.28f);
                    if (Math.abs(dx) > threshold && action == android.view.MotionEvent.ACTION_UP) swipeAway(dx);
                    else {
                        queueDragging = false;
                        animate().translationX(0f).alpha(1f).setDuration(180).start();
                    }
                    mode = NONE;
                }
                return true;
            }
            if (mode == LIFTED || mode == DRAG) {
                if (action == android.view.MotionEvent.ACTION_MOVE) {
                    if (mode == LIFTED) { mode = DRAG; startY = e.getRawY(); }
                    drag(e.getRawY() - startY);
                } else if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                    drop(mode == DRAG && action == android.view.MotionEvent.ACTION_UP);
                }
                return true;
            }
            return super.onTouchEvent(e);
        }

        private void lift() {
            if (mode != NONE) return;
            mode = LIFTED;
            queueDragging = true;
            target = index;
            if (getChildCount() > 0) getChildAt(0).setPressed(false);
            getParent().requestDisallowInterceptTouchEvent(true);
            Haptics.play(this, ui.prefs, Haptics.LIFT);
            setBackground(ui.round(ui.surfHi, 18)); // gives the shadow an outline to fall from
            animate().scaleX(1.03f).scaleY(1.03f).rotation(-1.2f).translationZ(ui.dp(10)).setDuration(180)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f)).start();
        }

        /** Follows the finger; the rows between where it was and where it would land slide one row the other way. */
        private void drag(float dy) {
            setTranslationY(dy);
            float h = getHeight();
            if (h <= 0) return;
            int first = index, last = index;
            while (first > 0 && ui.upcoming.get(first - 1).editable) first--;
            while (last + 1 < ui.upcoming.size() && ui.upcoming.get(last + 1).editable) last++;
            int next = Math.max(first, Math.min(last, index + Math.round(dy / h)));
            if (next == target) return;
            target = next;
            Haptics.play(this, ui.prefs, Haptics.DETENT);
            for (int i = 0; i < tracks.getChildCount(); i++) {
                View child = tracks.getChildAt(i);
                if (!(child instanceof QueueRow) || child == this) continue;
                int at = ((QueueRow) child).index;
                float shift = index < at && at <= target ? -h : target <= at && at < index ? h : 0f;
                if (child.getTag() == null || (Float) child.getTag() != shift) {
                    child.setTag(shift);
                    child.animate().translationY(shift).setDuration(180).setInterpolator(SpatchUi.EMPHASIZED).start();
                }
            }
        }

        private void drop(boolean moved) {
            int to = target;
            boolean moving = moved && to != index;
            mode = NONE;
            queueDragging = false;
            float h = getHeight();
            animate().scaleX(1f).scaleY(1f).rotation(0f).translationZ(0f).translationY(moving ? (to - index) * h : 0f).setDuration(200)
                .setInterpolator(SpatchUi.EMPHASIZED).withEndAction(() -> setBackground(null)).start();
            if (!moving) {
                settleOthers();
                if (!moved) queueActions(index, entry);
                return;
            }
            ui.command(15, ((long) to << 32) | index, entry.queueKey);
            // The queue redraws when the moved queue arrives; if it doesn't (the move was refused), everything eases back.
            postDelayed(() -> {
                if (!isAttachedToWindow()) return;
                animate().translationY(0f).setDuration(200).start();
                settleOthers();
            }, 900);
        }

        private void settleOthers() {
            for (int i = 0; i < tracks.getChildCount(); i++) {
                View child = tracks.getChildAt(i);
                if (child instanceof QueueRow && child != this) { child.setTag(null); child.animate().translationY(0f).setDuration(180).start(); }
            }
        }

        /** Slides off the side, then the rows below rise to close the gap before the queue is redrawn without it. */
        private void swipeAway(float dx) {
            float h = getHeight();
            animate().translationX(Math.signum(dx) * getWidth()).alpha(0f).setDuration(160).withEndAction(() -> {
                boolean below = false;
                for (int i = 0; i < tracks.getChildCount(); i++) {
                    View child = tracks.getChildAt(i);
                    if (child == this) { below = true; continue; }
                    if (below) child.animate().translationY(-h).setDuration(200).setInterpolator(SpatchUi.EMPHASIZED).start();
                }
                postDelayed(() -> { queueDragging = false; ui.command(10, index, entry.queueKey); }, 200);
            }).start();
        }
    }

    private void queueActions(int index, MediaEntry entry) {
        List<String> options = new ArrayList<>();
        List<Integer> commands = new ArrayList<>();
        if (entry.editable && index > 0 && ui.upcoming.get(index - 1).editable) { options.add("Move up"); commands.add(11); }
        if (entry.editable && index + 1 < ui.upcoming.size() && ui.upcoming.get(index + 1).editable) { options.add("Move down"); commands.add(12); }
        options.add("Add to playlist"); commands.add(-1);
        options.add(ui.downloadsScreen.downloadLabel(entry.uri)); commands.add(-2);
        if (entry.editable) { options.add("Remove from queue"); commands.add(10); }
        ui.sheet(entry.title, entry.subtitle, options.toArray(new String[0]), choice -> { if (commands.get(choice) == -1) ui.addToPlaylist(entry); else if (commands.get(choice) == -2) ui.downloadsScreen.downloadTapped(entry); else ui.command(commands.get(choice), index, entry.queueKey); });
    }

    static String speedLabel(float v) {
        return (Math.abs(v - Math.round(v)) < .01f ? String.valueOf(Math.round(v)) : String.format(java.util.Locale.ROOT, "%s", Float.toString(Math.round(v * 100) / 100f))) + "×";
    }

    private void openSpeed() {
        float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f};
        Option[] options = new Option[speeds.length];
        for (int i = 0; i < speeds.length; i++) options[i] = new Option(speedLabel(speeds[i]) + (speeds[i] == 1f ? "  (normal)" : ""), "", "", "play", Math.abs(ui.speed - speeds[i]) < .01f);
        ui.sheet("Playback speed", "For podcasts and audiobooks", options, c -> {
            ui.speed = speeds[c];
            if (ui.pSpeed != null) ui.pSpeed.setText(speedLabel(ui.speed));
            ui.command(SPEED, Math.round(speeds[c] * 100), "");
        });
    }

    private int sleepChoice;
    private Runnable sleepBadge;

    private static String formatSleepLeft(long ms) {
        if (ms < 600_000L) {
            long s = Math.max(1, (ms + 999) / 1000);
            return (s / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", s % 60);
        }
        return Math.max(1, (ms + 59_999) / 60_000) + " min";
    }

    private void scheduleSleep(long delayMs, int choice, String toast) {
        sleepChoice = choice;
        SpatchUi.sleepTotalMs = delayMs <= 0 ? 0 : (choice >= 0 ? delayMs : Math.max(SpatchUi.sleepTotalMs, delayMs));
        SpatchUi.MAIN.removeCallbacks(SpatchUi.SLEEP);
        SpatchUi.sleepAt = delayMs <= 0 ? 0 : SystemClock.uptimeMillis() + delayMs;
        if (delayMs > 0) SpatchUi.MAIN.postDelayed(SpatchUi.SLEEP, delayMs);
        if (sleepBadge != null) sleepBadge.run();
        ui.toast(toast);
    }

    private void openSleepTimer() {
        String[] names = {"Off", "15 minutes", "30 minutes", "45 minutes", "1 hour", "End of this track"};
        long left = SpatchUi.sleepAt - SystemClock.uptimeMillis();
        String note = left > 0 ? "Pausing in " + formatSleepLeft(left) : "Pause playback later";
        int current = left > 0 ? sleepChoice : 0;
        List<Option> options = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            options.add(new Option(names[i], "", "", i == 0 ? "close" : "timer", i == current));
            actions.add(() -> {
                long delay = idx == 0 ? 0 : idx == 5 ? Math.max(1000, ui.duration - ui.playhead() - 500) : new long[]{0, 15, 30, 45, 60}[idx] * 60_000L;
                scheduleSleep(delay, idx, idx == 0 ? "Sleep timer off" : "Pausing " + (idx == 5 ? "after this track" : "in " + names[idx]));
            });
        }
        if (left > 0) {
            options.add(new Option("+5 minutes", "Add 5 minutes", "", "timer", false));
            actions.add(() -> {
                long nextDelay = Math.max(60_000L, SpatchUi.sleepAt - SystemClock.uptimeMillis() + 5 * 60_000L);
                scheduleSleep(nextDelay, -1, "Pausing in " + formatSleepLeft(nextDelay));
            });
            if (left > 5 * 60_000L) {
                options.add(new Option("-5 minutes", "Subtract 5 minutes", "", "timer", false));
                actions.add(() -> {
                    long nextDelay = Math.max(60_000L, SpatchUi.sleepAt - SystemClock.uptimeMillis() - 5 * 60_000L);
                    scheduleSleep(nextDelay, -1, "Pausing in " + formatSleepLeft(nextDelay));
                });
            }
        }
        if (left > 0) ui.sheetExtra = ui.new SleepRingView();
        ui.sheet("Sleep timer", note, options.toArray(new Option[0]), choice -> actions.get(choice).run());
    }

    /** Lists the devices Spotify can play on and moves playback to the one you pick. */
    private void openDevices() {
        if (OfficialPlayback.enabled()) {
            ui.toast("Choose playback devices in official Spotify", true);
            return;
        }
        ui.toast("Looking for devices…");
        ui.submit(SpatchUi.PLAYLISTS, () -> {
            String[] f = SpatchUi.nativeDevices();
            final int level = SpatchUi.nativeVolume();
            ui.post(() -> {
                if (f == null || f.length < 5) { ui.toast("No devices found"); return; }
                if (level >= 0) ui.sheetExtra = ui.controls.new VolumeBar(level);
                int count = f.length / 5;
                Option[] devices = new Option[count];
                for (int i = 0; i < count; i++) {
                    boolean active = Boolean.parseBoolean(f[i * 5 + 3]), here = Boolean.parseBoolean(f[i * 5 + 4]);
                    String kind = f[i * 5 + 1];
                    String detail = (here ? "This phone" : kind) + (active ? " • Playing" : "");
                    devices[i] = new Option(f[i * 5], detail, "", here ? "devices" : "volume", active);
                }
                ui.sheet("Play on", "Pick where your music should play", devices, i -> {
                    String id = f[i * 5 + 2];
                    ui.submit(SpatchUi.PLAYLISTS, () -> {
                        String error = SpatchUi.nativeTransfer(id);
                        ui.post(() -> ui.toast(error == null || error.isEmpty() ? "Playing on " + f[i * 5] : "Couldn’t switch: " + error, true));
                    });
                });
            });
        });
    }

    private boolean share() {
        for (String kind : new String[]{"track", "episode"}) {
            String prefix = "spotify:" + kind + ":";
            if (!ui.uri.startsWith(prefix)) continue;
            String link = "https://open.spotify.com/" + kind + "/" + ui.uri.substring(prefix.length());
            ui.sheet(ui.title, ui.artist, new String[]{"Share song link", "Copy song link"}, c -> {
                if (c == 0) {
                    android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(android.content.Intent.EXTRA_TEXT, link);
                    ui.activity.startActivity(android.content.Intent.createChooser(send, ui.title));
                } else {
                    android.content.ClipboardManager clip = (android.content.ClipboardManager) ui.activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clip != null) clip.setPrimaryClip(android.content.ClipData.newPlainText(ui.title, link));
                }
            });
            return true;
        }
        return false;
    }

    void checkSaved(String track) {
        int request = ++savedRequest;
        savedUri = track;
        ui.saved = null;
        if (!track.startsWith("spotify:track:") && !track.startsWith("spotify:episode:") && !track.startsWith("spotify:preview:")) return;
        ui.submit(SpatchUi.DATA, () -> {
            int a = SpatchUi.nativeSaved(track);
            ui.post(() -> { if (request == savedRequest && track.equals(savedUri)) { ui.saved = a < 0 ? null : a == 1; ui.refresh(); } });
        });
    }

    /** A like's little burst: a ring pops outward and six dots fly off it, fading, over the heart. */
    private void burst(View host) {
        final float[] t = {0f};
        final int ringColour = ui.accent, dotColour = ui.accent2;
        android.graphics.drawable.Drawable pop = new android.graphics.drawable.Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(Canvas c) {
                float f = t[0], cx = host.getWidth() / 2f, cy = host.getHeight() / 2f, max = Math.min(cx, cy);
                int alpha = Math.round(255 * (1f - f));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(ui.dp(2.5f) * (1f - f) + 1);
                paint.setColor(ringColour);
                paint.setAlpha(alpha);
                c.drawCircle(cx, cy, max * (.35f + .6f * f), paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(dotColour);
                paint.setAlpha(alpha);
                for (int i = 0; i < 6; i++) {
                    double a = Math.PI * 2 * i / 6 - Math.PI / 2;
                    float d = max * (.45f + .5f * f);
                    c.drawCircle(cx + (float) Math.cos(a) * d, cy + (float) Math.sin(a) * d, ui.dp(2.6f) * (1f - f * .6f), paint);
                }
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(android.graphics.ColorFilter filter) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
        pop.setBounds(0, 0, host.getWidth(), host.getHeight());
        host.getOverlay().add(pop);
        android.animation.ValueAnimator run = android.animation.ValueAnimator.ofFloat(0f, 1f);
        run.setDuration(520);
        run.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        run.addUpdateListener(a -> { t[0] = (float) a.getAnimatedValue(); pop.invalidateSelf(); host.invalidate(); });
        run.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) { host.getOverlay().remove(pop); }
        });
        run.start();
    }

    private void openFromPlayer(String link, String name, String detail) {
        if (link.isEmpty()) return;
        ui.tick(ui.player);
        closePlayer();
        ui.playlistScreen.openPlaylist(new MediaEntry(name, detail, link, link.startsWith("spotify:album:") ? ui.image : "", -1));
    }

    private void toggleSaved() {
        if (!ui.uri.isEmpty()) setLikedSong(new MediaEntry(ui.title, ui.artist, ui.uri, ui.image, -1), !Boolean.TRUE.equals(ui.saved));
    }

    void setLikedSong(MediaEntry song, boolean want) {
        String track = song.uri;
        boolean current = track.equals(ui.uri);
        Boolean before = current ? ui.saved : song instanceof Song ? ((Song) song).liked : null;
        int request = current ? ++savedRequest : -1;
        if (current) { savedUri = track; ui.saved = want; }
        if (song instanceof Song) ((Song) song).liked = want;
        ui.refresh();
        if (want) {
            // Played a beat late so it follows the heart's tap instead of cutting it off.
            View felt = ui.pLike != null ? ui.pLike : ui;
            felt.postDelayed(() -> Haptics.play(felt, ui.prefs, Haptics.LIKE), 90);
        }
        if (want && current && ui.motion() && ui.pLike != null) {
            ui.pLike.setScaleX(.5f);
            ui.pLike.setScaleY(.5f);
            ui.pLike.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(new android.view.animation.OvershootInterpolator(3.2f)).start();
            if (ui.pLike.getParent() instanceof View) burst((View) ui.pLike.getParent());
            Confetti.hearts(ui.pLike, ui.prefs, ui.accent, ui.accent2, true);
        }
        ui.submit(SpatchUi.COMMANDS, () -> {
            boolean ok = SpatchUi.nativeSave(track, want);
            if (ok) SpatchWidget.likedChanged(track, want);
            ui.post(() -> {
                if (ui.closed) return;
                if (!ok) {
                    if (request == savedRequest && track.equals(ui.uri)) ui.saved = before;
                    if (song instanceof Song && ((Song) song).liked == want) ((Song) song).liked = Boolean.TRUE.equals(before);
                }
                ui.refresh();
                ui.toast(!ok ? "Couldn’t update Liked Songs" : want ? "Added to Liked Songs" : "Removed from Liked Songs");
            });
        });
    }
}
