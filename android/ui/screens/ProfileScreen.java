package spatch;

import spatch.ArtworkViews.Art;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Set;

/** Profile and library stats pages, plus cached account loading. */
final class ProfileScreen {
    private final SpatchUi ui;
    ProfileScreen(SpatchUi ui) { this.ui = ui; }

    String profileName = "", profileUsername = "", profileImage = "", profileUri = "", profileError = "";
    boolean profileLoading, profileAnnounce;
    long profileAt, profileStartedAt;
    int profileTicket, profileAttempts;
    /** Asks again for the account until it's known (the library, which it's learned from, may not be ready yet). */
    final Runnable profileRetry = () -> loadProfile(true);
    private final Set<Art> avatars = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    void loadSaved() {
        profileName = ui.prefs.getString("profile_name", "");
        profileUsername = ui.prefs.getString("profile_user", "");
        profileImage = ui.prefs.getString("profile_image", "");
        profileUri = ui.prefs.getString("profile_uri", "");
    }

    Art profilePhoto() {
        Art photo = ui.artwork.new Art(Art.CIRCLE, false);
        photo.letter = SpatchUi.initial(profileName.isEmpty() ? profileUsername.isEmpty() ? "You" : profileUsername : profileName);
        photo.bind(profileImage);
        avatars.add(photo);
        return photo;
    }

    /** A short "updated Xs/Xm/Xh ago" style label from an `uptimeMillis()` timestamp. */
    private static String ago(long at) {
        long secs = (SystemClock.uptimeMillis() - at) / 1000;
        if (secs < 5) return "just now";
        if (secs < 60) return secs + "s ago";
        long mins = secs / 60;
        if (mins < 60) return mins + "m ago";
        return (mins / 60) + "h ago";
    }

    void loadProfile(boolean force) {
        if (ui.closed) return;
        long now = SystemClock.uptimeMillis();
        // A load that has hung for 20 s no longer blocks a new one (it used to, so Refresh did nothing).
        boolean hung = profileLoading && now - profileStartedAt > 20_000;
        if (profileLoading && !hung) return;
        if (!force && profileAt != 0 && now - profileAt < (profileUsername.isEmpty() ? 5_000 : 60_000)) return;
        ui.removeCallbacks(profileRetry);
        profileLoading = true;
        profileStartedAt = now;
        final int ticket = ++profileTicket;
        ui.submit(SpatchUi.PLAYLISTS, () -> {
            String[] result;
            try { result = SpatchUi.nativeProfile(); }
            catch (RuntimeException | LinkageError failed) { result = new String[]{"", "", "", "", failed.toString()}; }
            final String[] info = result;
            ui.post(() -> {
                if (ui.closed || ticket != profileTicket) return; // a newer load or detach took over
                profileLoading = false;
                profileAt = SystemClock.uptimeMillis();
                if (info != null && info.length >= 5) {
                    boolean fallback = !info[4].isEmpty();
                    if (!info[1].isEmpty()) {
                        // A failed profile fetch falls back to the username; keep the saved name/photo for that account,
                        // but let a successful fetch update or clear them, and give a newly discovered username fresh retries.
                        boolean same = info[1].equals(profileUsername);
                        if (!same) profileAttempts = 0;
                        String image = fallback && info[2].isEmpty() && same ? profileImage : info[2];
                        String name = fallback && same && !profileName.isEmpty() && info[0].equals(info[1]) ? profileName : info[0];
                        profileName = name; profileUsername = info[1]; profileImage = image; profileUri = info[3];
                        ui.prefs.edit().putString("profile_name", profileName).putString("profile_user", profileUsername)
                            .putString("profile_image", profileImage).putString("profile_uri", profileUri).apply();
                    }
                    // A failed lookup never blanks the account saved from last time.
                    profileError = !fallback && info[1].isEmpty() ? "Profile information is not available yet" : info[4];
                    if (!profileError.isEmpty() && profileUsername.isEmpty()) profileName = "";
                    for (Art photo : avatars) {
                        photo.letter = SpatchUi.initial(profileName.isEmpty() ? profileUsername.isEmpty() ? "You" : profileUsername : profileName);
                        photo.bind(profileImage);
                        photo.invalidate();
                    }
                } else profileError = "Profile information is not available yet";
                if (!profileError.isEmpty() && (profileUsername.isEmpty() || profileAttempts < 12)) {
                    // Keep trying with a growing pause: 2, 4, 8, 16, then every 30 seconds (twelve times if the
                    // saved account is already showing).
                    profileAttempts++;
                    if (ui.isAttachedToWindow() && ui.getWindowVisibility() == View.VISIBLE) {
                        ui.postDelayed(profileRetry, Math.min(30_000, 2_000L << Math.min(profileAttempts - 1, 4)));
                    }
                } else if (profileError.isEmpty()) profileAttempts = 0;
                if (profileAnnounce) {
                    profileAnnounce = false;
                    String msg = profileUsername.isEmpty()
                        ? "Couldn’t read your account yet. Spatch will keep trying."
                        : profileError.isEmpty() ? "Signed in as @" + profileUsername : "Couldn’t refresh profile: " + profileError;
                    ui.toast(msg);
                }
                if (ui.tab == SpatchUi.PROFILE && ui.playlist == null) ui.showPage();
            });
        });
    }

    private String tabLabel(int t) {
        switch (t) {
            case SpatchUi.HOME: return "Home";
            case SpatchUi.SEARCH: return "Search";
            case SpatchUi.LIBRARY: return "Library";
            case SpatchUi.SETTINGS: return "Settings";
            case SpatchUi.PROFILE: return "Profile";
            case SpatchUi.STATS: return "Your listening";
            default: return "Back";
        }
    }

    /**
     * Spotify's own screens do the sign-in. Starting its login activity from here with hand-built extras hung after the
     * credentials were entered, while Spotify's own Add account (account switching) works, so this reveals Spotify's
     * UI instead; its "Back to Spatch" pill returns here.
     */
    private void openLogin() {
        ui.toast("Open your profile in Spotify and choose Add account", true);
        ui.openNativeSpotify();
    }

    /**
     * Spatch's own account switcher: the accounts saved on this phone, with the one in use marked, and Add another
     * account. Picking one hands it to Spotify's switching screen, which signs in and restarts as that account. If
     * Spotify's switcher can't be reached (another Spotify version, say), it falls back to Spotify's own screens.
     */
    private void openSwitcher() {
        ui.submit(SpatchUi.DATA, () -> {
            java.util.List<AccountSwitcher.Account> accounts = AccountSwitcher.accounts();
            ui.post(() -> {
                if (accounts.isEmpty()) { openLogin(); return; }
                SpatchUi.Option[] options = new SpatchUi.Option[accounts.size() + 1];
                for (int i = 0; i < accounts.size(); i++) {
                    AccountSwitcher.Account a = accounts.get(i);
                    boolean current = a.username.equals(profileUsername);
                    options[i] = new SpatchUi.Option(a.name, current ? "@" + a.username + " · in use" : "@" + a.username, a.image, "artist", current);
                }
                options[accounts.size()] = new SpatchUi.Option("Add another account", "Signs in with Spotify’s own screens", "", "add", false);
                ui.sheet("Switch account", "Accounts saved on this phone", options, pick -> {
                    if (pick == accounts.size()) { openLogin(); return; }
                    AccountSwitcher.Account a = accounts.get(pick);
                    if (a.username.equals(profileUsername)) return;
                    ui.toast("Switching to " + a.name + "…");
                    if (!AccountSwitcher.switchTo(ui.activity, a.username)) openLogin();
                });
            });
        });
    }

    /** What Spatch knows about the connection to Spotify (shown in Settings → Developer, to copy for whoever is helping). */
    String connectionReport() {
        String[] c;
        try { c = SpatchUi.nativeConnection(); } catch (RuntimeException | LinkageError failed) { c = null; }
        String library = c != null && c.length > 0 ? c[0] : "unknown";
        String username = !profileUsername.isEmpty() ? "@" + profileUsername : c != null && c.length > 1 && !c[1].isEmpty() ? "@" + c[1] : "not found yet";
        String lookup = c != null && c.length > 2 ? c[2] : "";
        StringBuilder report = new StringBuilder("Spatch build ").append(SpatchUi.nativeBuild())
            .append("\nLibrary: ").append(library)
            .append("\nUsername: ").append(username)
            .append("\nProfile: ").append(profileError.isEmpty() ? (profileLoading ? "loading" : "ok") : profileError);
        if (!lookup.isEmpty()) report.append("\nLast lookup: ").append(lookup);
        return report.toString();
    }

    /** Asks Spotify for the name and photo again, saying so. */
    void refreshNow() {
        profileAnnounce = true;
        ui.toast(profileLoading ? "Still checking your Spotify account…" : "Checking your Spotify account…");
        loadProfile(true);
    }

    /** When the name and photo were last read, for the refresh row. */
    String refreshNote() {
        return profileUsername.isEmpty() ? "Spatch is still working out who you are. Tap to check now."
            : profileLoading ? "Checking your Spotify account…"
            : profileAt == 0 ? "Reload your name and photo from Spotify"
            : "Reload your name and photo from Spotify · Updated " + ago(profileAt);
    }

    View profilePage() {
        LinearLayout page = ui.column();
        page.addView(ui.backHeader(ui.tabHistory.isEmpty() ? "Back" : tabLabel(ui.tabHistory.peek()), false), ui.lp(-2, ui.dp(36)));
        ui.pageHeading(page, "Your profile", false);
        LinearLayout identity = ui.settingsScreen.card(page, "Spotify account");
        LinearLayout photo = ui.row();
        photo.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16));
        photo.addView(profilePhoto(), ui.lp(ui.dp(88), ui.dp(88)));
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(18), 0, 0, 0);
        words.addView(ui.text(profileName.isEmpty() ? "Your profile" : profileName, 24, () -> ui.ink, true));
        TextView profileUsernameLine = ui.text(profileUsername.isEmpty() ? (profileLoading ? "Connecting to your Spotify account…" : "Couldn’t read your username yet. Still trying.") : "@" + profileUsername, 13, () -> ui.inkDim, false);
        if (!profileUsername.isEmpty()) ui.oneLine(profileUsernameLine);
        words.addView(profileUsernameLine);
        if (profileUsername.isEmpty() && !profileError.isEmpty() && !profileLoading) words.addView(ui.text(profileError, 12, () -> ui.inkDim, false));
        photo.addView(words, ui.weight());
        identity.addView(photo, ui.fill(-2));
        if (!profileUri.isEmpty()) ui.settingsScreen.settingsAction(identity, "Copy profile link", "Share your Spotify profile", () -> {
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ui.activity.getSystemService(Context.CLIPBOARD_SERVICE);
            String link = profileUri.startsWith("spotify:user:") ? "https://open.spotify.com/user/" + android.net.Uri.encode(profileUri.substring(13)) : profileUri;
            if (clipboard != null) clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Spotify profile", link));
            ui.toast("Profile link copied");
        });
        if (!CoreBridge.isHeadlessHost()) {
            ui.settingsScreen.settingsAction(identity, "Switch account", "Your saved accounts, or add another", this::openSwitcher);
        }
        // Troubleshooting (connection details, refreshing, the test sign-in, Spotify's own screens) lives in
        // Settings → Developer; this page is about you and your music.
        LinearLayout music = ui.settingsScreen.card(page, "Your music");
        ui.settingsScreen.settingsAction(music, "Your listening", "Minutes, streaks and what's on repeat", () -> ui.goFromLink(SpatchUi.STATS));
        ui.settingsScreen.settingsAction(music, "Your playlists", "Open your library", () -> { ui.filter = 0; ui.goFromLink(SpatchUi.LIBRARY); });
        ui.settingsScreen.settingsAction(music, "Create a playlist", "Start a new collection", () -> { ui.creation.pendingPlaylistSong = null; ui.creation.openCreatePlaylist(false); });
        return ui.scrolling(page);
    }

    /**
     * A recap from Spatch's own play log (kept on the phone) and what it already has cached: this week's minutes,
     * plays and streak, the songs and artists on repeat, then counts by kind and the recent shelf.
     */
    View statsPage() {
        LinearLayout page = ui.column();
        page.addView(ui.backHeader(ui.tabHistory.isEmpty() ? "Back" : tabLabel(ui.tabHistory.peek()), false), ui.lp(-2, ui.dp(36)));
        ui.pageHeading(page, "Your listening", false);
        LinearLayout listening = ui.column();
        page.addView(listening, ui.fill(-2));
        long now = System.currentTimeMillis(), zone = java.util.TimeZone.getDefault().getOffset(now);
        ui.submit(SpatchUi.DATA, () -> {
            String[] stats = PackedStrings.unpackStrings(SpatchUi.nativePlayStats(now, zone));
            ui.post(() -> listening(listening, stats));
        });
        int[] counts = new int[4]; // playlists, albums, artists, podcasts, by chip index
        for (MediaEntry e : ui.entries(-1, "", false, 4000)) if (e.category >= 0 && e.category < counts.length) counts[e.category]++;
        LinearLayout glance = ui.settingsScreen.card(page, "Saved");
        if (ui.motion()) {
            android.view.animation.AnimationSet rise = new android.view.animation.AnimationSet(true);
            rise.addAnimation(new android.view.animation.AlphaAnimation(0f, 1f));
            rise.addAnimation(new android.view.animation.TranslateAnimation(0, 0, ui.dp(18), 0));
            rise.setDuration(320);
            rise.setInterpolator(new android.view.animation.DecelerateInterpolator(2f));
            glance.setLayoutAnimation(new android.view.animation.LayoutAnimationController(rise, .07f));
        }
        String[] kindNames = {"Playlists", "Albums", "Artists", "Podcasts"};
        for (int i = 0; i < counts.length; i++) {
            LinearLayout row = ui.row();
            row.setPadding(ui.dp(18), ui.dp(10), ui.dp(18), ui.dp(10));
            row.addView(ui.text(kindNames[i], 15, () -> ui.ink, false), ui.weight());
            row.addView(ui.text(String.valueOf(counts[i]), 15, () -> ui.inkDim, true));
            glance.addView(row, ui.fill(-2));
        }
        int total = counts[0] + counts[1] + counts[2] + counts[3];
        TextView totalNote = ui.text(total == 1 ? "1 item saved" : total + " items saved, across everything Spatch can see in your library", 12, () -> ui.inkDim, false);
        totalNote.setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(12));
        glance.addView(totalNote);
        ui.homeScreen.shelf(page, "Recently played", ui.homeScreen.recent, null);
        return ui.scrolling(page);
    }

    /** Fills the listening section from `nativePlayStats`: four totals, then counted songs, then counted artists. */
    private void listening(LinearLayout box, String[] s) {
        boolean logging = ui.pref("play_log", true);
        if (s == null || s.length < 6 || "0".equals(s[3])) {
            box.addView(logging ? ui.emptyState("note", "badge6", "Your listening shows up here", "Play a song for 30 seconds and it starts counting")
                : ui.emptyState("note", "badge6", "The play log is off", "Turn on Keep a play log in Settings → Downloads & storage"), ui.fill(-2));
            return;
        }
        if (!logging) {
            TextView off = ui.text("The play log is off, so nothing new is being counted", 13, () -> ui.inkDim, false);
            off.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
            box.addView(off);
        }
        LinearLayout tiles = ui.row();
        tiles.setPadding(0, ui.dp(8), 0, 0);
        String[][] totals = {{s[0], "1".equals(s[0]) ? "minute" : "minutes", "this week"}, {s[1], "1".equals(s[1]) ? "play" : "plays", "this week"},
            {s[2], "day streak", "0".equals(s[2]) ? "play today to start" : "and counting"}};
        for (int i = 0; i < totals.length; i++) {
            LinearLayout tile = ui.column();
            tile.setPadding(ui.dp(14), ui.dp(14), ui.dp(10), ui.dp(14));
            int tint = i;
            ui.bgRound(tile, 24, () -> SpatchUi.blend(ui.surf, tint == 1 ? ui.accent2 : ui.accent, .16f));
            TextView number = ui.text("0", 34, () -> ui.ink, true);
            number.setIncludeFontPadding(false);
            number.setLetterSpacing(-.02f);
            tile.addView(number);
            tile.addView(ui.text(totals[i][1], 13, () -> ui.ink, true));
            tile.addView(ui.text(totals[i][2], 12, () -> ui.inkDim, false));
            countUp(number, PlaylistScreen.parseInt(totals[i][0]), i * 90);
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) at.leftMargin = ui.dp(10);
            tiles.addView(tile, at);
        }
        box.addView(tiles, ui.fill(-2));
        TextView story = ui.pill("Play your week", () -> WeekStory.open(ui, s));
        ((LinearLayout.LayoutParams) story.getLayoutParams()).gravity = android.view.Gravity.CENTER_HORIZONTAL;
        box.addView(story);
        // Counts are clamped to what the array holds, so a short reply can't index past its end.
        int at = 4, songs = Math.max(0, Math.min(PlaylistScreen.parseInt(s[at++]), (s.length - at) / 5));
        if (songs > 0) {
            LinearLayout card = ui.settingsScreen.card(box, "On repeat");
            java.util.List<String> uris = new java.util.ArrayList<>();
            for (int i = 0; i < songs; i++) uris.add(s[at + i * 5]);
            for (int i = 0; i < songs; i++, at += 5) {
                String uri = s[at], title = s[at + 1], artist = s[at + 2], image = s[at + 3];
                int plays = PlaylistScreen.parseInt(s[at + 4]);
                LinearLayout line = ui.row();
                line.setGravity(android.view.Gravity.CENTER_VERTICAL);
                line.setPadding(ui.dp(14), ui.dp(8), ui.dp(18), ui.dp(8));
                TextView rank = ui.text(String.valueOf(i + 1), 20, () -> ui.accent, true);
                rank.setGravity(android.view.Gravity.CENTER);
                line.addView(rank, ui.lp(ui.dp(26), -2));
                Art art = ui.artwork.new Art(Art.ROUNDED, false);
                art.letter = SpatchUi.initial(title);
                art.bind(image);
                LinearLayout.LayoutParams artAt = ui.lp(ui.dp(48), ui.dp(48));
                artAt.setMargins(ui.dp(8), 0, ui.dp(14), 0);
                line.addView(art, artAt);
                LinearLayout words = ui.column();
                TextView name = ui.text(title, 15, () -> ui.ink, true);
                ui.oneLine(name);
                TextView by = ui.text(artist, 13, () -> ui.inkDim, false);
                ui.oneLine(by);
                words.addView(name);
                words.addView(by);
                line.addView(words, ui.weight());
                line.addView(ui.text(plays == 1 ? "1 play" : plays + " plays", 13, () -> ui.inkDim, false));
                ui.tappable(line, "Play " + title, .98f, () -> ui.command(PlayerScreen.PLAY, 0, uri));
                card.addView(line, ui.fill(-2));
            }
            if (songs > 1) {
                // The first plays now and the rest line up behind it, in order.
                TextView all = ui.text("Play these " + songs, 14, () -> ui.accent, true);
                all.setPadding(ui.dp(18), ui.dp(10), ui.dp(18), ui.dp(12));
                ui.tappable(all, "Play these " + songs + " songs", () -> {
                    ui.command(PlayerScreen.PLAY, 0, uris.get(0));
                    for (int i = 1; i < uris.size(); i++) ui.command(PlayerScreen.QUEUE_ADD, 0, uris.get(i));
                    ui.toast("Playing your " + songs + " most played");
                });
                card.addView(all, ui.lp(-2, -2));
            }
        }
        int artists = at < s.length ? Math.max(0, Math.min(PlaylistScreen.parseInt(s[at++]), (s.length - at) / 2)) : 0;
        if (artists > 0) {
            LinearLayout card = ui.settingsScreen.card(box, "Top artists");
            int most = Math.max(1, PlaylistScreen.parseInt(s[at + 1]));
            for (int i = 0; i < artists; i++, at += 2) {
                int plays = PlaylistScreen.parseInt(s[at + 1]);
                LinearLayout entry = ui.column();
                entry.setPadding(ui.dp(18), ui.dp(9), ui.dp(18), ui.dp(9));
                LinearLayout words = ui.row();
                TextView name = ui.text(s[at], 15, () -> ui.ink, true);
                ui.oneLine(name);
                words.addView(name, ui.weight());
                words.addView(ui.text(plays == 1 ? "1 play" : plays + " plays", 13, () -> ui.inkDim, false));
                entry.addView(words, ui.fill(-2));
                // A bar per artist, as long as their share of the leader's plays, that grows in when the page opens.
                View bar = new View(ui.activity);
                ui.bgRound(bar, 4, i == 0 ? () -> ui.accent : () -> SpatchUi.blend(ui.surfHi, ui.accent, .55f));
                LinearLayout track = ui.row();
                ui.bgRound(track, 4, () -> ui.surfHi);
                track.addView(bar, new LinearLayout.LayoutParams(0, -1, plays));
                track.addView(new View(ui.activity), new LinearLayout.LayoutParams(0, -1, Math.max(0, most - plays)));
                LinearLayout.LayoutParams trackAt = ui.fill(ui.dp(8));
                trackAt.topMargin = ui.dp(7);
                entry.addView(track, trackAt);
                if (ui.motion()) {
                    bar.setPivotX(0f);
                    bar.setScaleX(0f);
                    bar.animate().scaleX(1f).setStartDelay(200 + i * 70L).setDuration(620).setInterpolator(SpatchUi.EMPHASIZED).start();
                }
                card.addView(entry, ui.fill(-2));
            }
        }
        if (at + 24 <= s.length) {
            float[] hours = new float[24];
            int peak = 0;
            for (int h = 0; h < 24; h++) {
                hours[h] = PlaylistScreen.parseInt(s[at + h]);
                if (hours[h] > hours[peak]) peak = h;
            }
            if (hours[peak] > 0) {
                LinearLayout card = ui.settingsScreen.card(box, "When you listen");
                String label = hourName(peak);
                card.addView(new ListeningClock(hours, peak, label), ui.fill(ui.dp(230)));
                String kind = WeekStory.listener(peak);
                TextView note = ui.text("You're " + kind + ": most of your listening lands around " + label, 13, () -> ui.inkDim, false);
                note.setGravity(android.view.Gravity.CENTER);
                note.setPadding(ui.dp(18), 0, ui.dp(18), ui.dp(12));
                card.addView(note, ui.fill(-2));
            }
        }
    }

    static String hourName(int hour) {
        return hour == 0 ? "midnight" : hour == 12 ? "noon" : (hour % 12) + (hour < 12 ? " AM" : " PM");
    }

    /**
     * The day as a clock face: one bar per hour (midnight at the top, turning clockwise), as long as the minutes heard
     * in it, the busiest hour in the accent colour. The bars grow out from the face when the card appears.
     */
    private final class ListeningClock extends View {
        private final float[] hours;
        private final int peak;
        private final String label;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float grown;
        private android.animation.ValueAnimator growing;

        ListeningClock(float[] hours, int peak, String label) {
            super(ui.activity);
            this.hours = hours;
            this.peak = peak;
            this.label = label;
            setContentDescription("Most listening around " + label);
            grown = ui.motion() ? 0f : 1f;
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (grown >= 1f) return;
            android.animation.ValueAnimator grow = android.animation.ValueAnimator.ofFloat(0f, 1f);
            grow.setDuration(900);
            grow.setStartDelay(250);
            grow.setInterpolator(SpatchUi.EMPHASIZED);
            grow.addUpdateListener(a -> { grown = (float) a.getAnimatedValue(); invalidate(); });
            growing = grow;
            grow.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (growing != null) growing.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, outer = Math.min(cx, cy) - ui.dp(22), inner = outer * .42f;
            float most = hours[peak];
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(SpatchUi.blend(ui.surf, ui.accent, .12f));
            c.drawCircle(cx, cy, inner - ui.dp(6), paint);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeWidth(ui.dp(7));
            for (int h = 0; h < 24; h++) {
                double a = -Math.PI / 2 + h / 24.0 * Math.PI * 2;
                // Even a quiet hour shows a stub, so the face reads as a full day.
                float reach = inner + ui.dp(4) + (outer - inner - ui.dp(4)) * (.04f + .96f * hours[h] / most) * grown;
                paint.setColor(h == peak ? ui.accent : SpatchUi.blend(ui.surfHi, ui.accent, hours[h] > 0 ? .45f : .1f));
                float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
                c.drawLine(cx + cos * inner, cy + sin * inner, cx + cos * reach, cy + sin * reach, paint);
            }
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            // Midnight, 6 AM, noon and 6 PM around the face, so the day reads at a glance.
            paint.setColor(ui.inkDim);
            paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 10, getResources().getDisplayMetrics()));
            float mid = -(paint.ascent() + paint.descent()) / 2f;
            String[] marks = {"12a", "6a", "12p", "6p"};
            for (int q = 0; q < 4; q++) {
                double a = -Math.PI / 2 + q * Math.PI / 2;
                c.drawText(marks[q], cx + (float) Math.cos(a) * (outer + ui.dp(12)), cy + (float) Math.sin(a) * (outer + ui.dp(12)) + mid, paint);
            }
            paint.setColor(ui.ink);
            paint.setFakeBoldText(true);
            paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 18, getResources().getDisplayMetrics()));
            c.drawText(label, cx, cy - (paint.ascent() + paint.descent()) / 2f, paint);
            paint.setFakeBoldText(false);
        }
    }

    /** Stops `animator` if `view` leaves the screen first. */
    static void stopWhenGone(View view, android.animation.Animator animator) {
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { animator.cancel(); v.removeOnAttachStateChangeListener(this); }
        });
    }

    /** Counts a big number up from zero, quickly, so the totals land with a little flourish. */
    private void countUp(TextView number, int to, long delay) {
        if (!ui.motion() || to <= 0) { number.setText(String.valueOf(to)); return; }
        android.animation.ValueAnimator count = android.animation.ValueAnimator.ofInt(0, to);
        count.setDuration(Math.min(1100, 500 + to * 4L));
        count.setStartDelay(delay);
        count.setInterpolator(new android.view.animation.DecelerateInterpolator(2f));
        count.addUpdateListener(a -> number.setText(String.valueOf(a.getAnimatedValue())));
        stopWhenGone(number, count);
        count.start();
    }
}
