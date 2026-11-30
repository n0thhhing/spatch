# Spatch UI

Spatch runs over Spotify's existing core inside the patched Android package. Rust decodes playback and library data, dispatches commands, owns the current navigation route, and generates the paths for the artwork, wave, and transport controls. Android's GPU-backed Canvas draws these paths. Android views provide text, accessibility, scrolling, and touch input.

The launcher mounts Spatch and hides Spotify's activity content. Spatch handles navigation, including Back. This build expects an existing Spotify session. It has no Spatch sign-in screen.

## Build

Install the Rust Android target, cargo-ndk, protoc, Android SDK platform 35 or later, and the Android build tools. From the repository root:

```sh
cargo test --locked --manifest-path app/Cargo.toml
cargo ndk -t arm64-v8a -P 29 build --release --locked --manifest-path app/Cargo.toml
cargo build --release --locked
```

Set `ANDROID_NDK_HOME` to the installed NDK if cargo-ndk cannot locate it. The patcher reads `app/target/aarch64-linux-android/release/libspatch_app.so` or the file specified by `SPATCH_APP_SO`. It adds the library and the helper DEX to the base APK.

Home, Search, Library and + live in the bottom navigator. Tap a destination or slide across the bar and release to switch; a single indicator follows the pointer and settles into the selected destination. Your Spotify avatar at the top right opens a menu with Profile, Settings, Queue and Downloads. The + button opens a menu above the navigator with Playlist, Collaborative playlist, Mixed playlist, Blend, Prompted Playlist and Jam. Playlist opens the blank/current-queue form. Other options open Spotify’s own authenticated creation screens with a Back to Spatch control; Collaborative and Mixed use Spotify’s native creator menu so its account eligibility is preserved. Long-press a song to add it to an existing or new playlist.

Profile has one entry in the account menu; Settings groups appearance, playback, sound, navigation, storage and developer diagnostics. New installations start in dark mode, with System and Light still available. Navigation dragging and hiding the navigator/mini player while scrolling are configurable. Motion, haptics, player visuals and the legacy Spatch play/pause confetti can be tuned or disabled; Reduce motion suppresses the animations and confetti.

In **Appearance → Player visuals**, choose Few/Normal/Many motes and Dots/Stars/Hearts/Mix.
Motes slow down and dim on pause, then resume from their resting positions when playback starts.
Backdrop blur offers Soft (the default), Deep (more diffuse colour) and Streaks (horizontal blur).
The backdrop and motes each have an off switch; Reduce motion keeps the particles still.

Equalizer & sound opens directly to a draggable 10-band curve with 0.1 dB fine adjustment, eight presets, a saved custom curve, reset and curve bypass. It also includes searchable [AutoEq headphone corrections](https://github.com/jaakkopasanen/AutoEq), custom GraphicEQ text import, correction intensity, ISO 226 equal loudness, bass boost, natural/transient/sustain bass tuning, reverb, virtualizer, automatic/manual attenuation, limiter controls, independent left/right attenuation, preferred processing buffer and legacy output-mix compatibility. These controls cover the processing stages documented in [Wavelet’s feature guide](https://pittvandewitt.github.io/Wavelet/Features/); they use Android effects, not Wavelet’s proprietary implementation. AutoEq listings and the chosen profile download from the AutoEq project on GitHub; imported profiles are validated before replacing the saved curve.

Advanced EQ uses Android DynamicsProcessing with 64 bands for headphone corrections, falling back to 32/10 bands or the device equalizer when needed. Advanced dynamics and channel balance need DynamicsProcessing; bass boost, virtualizer and insert reverb depend on the device’s effects. Settings reports unavailable effects instead of treating a successful toggle as proof of processing. Legacy mode may affect other apps’ audio. Spotify’s own session hooks provide detection without Wavelet’s cross-app DUMP/notification access setup. Acoustic results and manufacturer support still need testing on a physical phone.

The **Visualizer** choice offers Bars, Ring, Off, Contour, Shapes and Scope, with a live preview under it. **Response**
sets how the bars and contour answer: Calm, Normal, Lively (the plain shape with the top lifted a little and a punch
on every hit) or Decibels (the classic equalizer scale). With **Read audio directly** the analysis runs at full
precision with a 4096-sample window below 320 Hz; Android's Visualizer gives an 8-bit FFT. Scope draws the waveform
round the cover. Shapes cuts the cover to Material 3 Expressive
shapes (cookies, clovers, bursts, a flower, rounded polygons) chosen by the music: soft cookies for quiet passages,
round lobes for bass-heavy ones, points for bright ones and polygons in between. Each song is judged against itself
(the last second against the last eight), so drops, breakdowns and bright choruses switch the family whatever the
song's loudness; within a family the shape moves on every eight kicks. Changes land on a kick; when the music can't be
read, each song keeps one shape. The choice is made in Rust (`spectrum::ShapePicker`); Android only animates it. The outline around it keeps its form and breathes with the bass. With GPU effects on (Android 13+) a shader draws the cut, a rim of light and an
outer glow; otherwise the cover is clipped to the same outline. The play button and empty-state badges use the same
cookie shapes.

**Your listening** (Profile → Your listening) is built from a play log kept on the phone, per account: a song counts
once it has played for 30 seconds, and its full time heard is added when it pauses or ends. The page shows this
week's minutes and plays, the day streak, the songs on repeat and top artists of the last four weeks, and a clock of
the hours you listen. **Play your week** turns the same highlights into full-screen story cards (tap to move, hold to
pause), ending with a picture of the week to share; once the week has ten minutes in it, a **Your week so far** card
on Home opens it too. Home's **On repeat** shelf shows songs heard at least twice lately, and **Around this time** the songs you usually
play within an hour of now (Settings can hide either).

Hold a lyric line (or use the share button in the lyrics bar) to share it, with the line after it, as a picture; the
sheet can add lines up to four or take one away. The card is saved to Pictures/Spatch and handed to Android's share
sheet (Android 10+), or the lines can be copied. The play log can be turned off or cleared in Downloads & storage.

The queue's **Clear queue** takes out every song you added yourself in one request; the list keeps playing on.

**Follow the music** makes the immersive glow, shockwaves and motes react to Spotify’s playback session; Android lists that capture as microphone access. Live Spotify search, profile and playlist mutation use the existing authenticated core session.

The playback line straightens during drag-seeking and hold-to-seek, then returns to its playing
wave when released. Track changes, restarts, repeats, seeks and duration corrections ease the
line and mini-player progress ring from their visible position. Dragging follows the finger
directly; canceling a drag eases back to playback. Reduce motion keeps position changes immediate.

If Spotify's account services omit playlist song details, Spatch fills public names, artists,
artwork, albums and durations through Spotify's anonymous embed catalog in bounded batches.
Playlist membership and playback still use your signed-in Spotify session. Successful public
details are cached; failed requests back off. Local files and songs absent from the public catalog
can still lack details. See [the request contract](../docs/spotify-map.md#public-song-details-fallback).

Long-press a song in search, an album, a playlist or the queue and choose **Add to playlist**.
The player keeps its plain heart beside the title for one-tap liking. Hold the artwork to open
song options, including **Add to playlist**. The sheet shows playlists Spotify
marks editable (including collaborations), lets you search them, and offers **New playlist** with
the song included. Read-only saved playlists are excluded. Adds append to the end;
errors stay visible as feedback rather than reporting success.

Private saved screen answers are namespaced by verified account identity. Before that identity is
known they remain in memory only. Entering Spotify authentication closes subscriptions, discards
account state and removes the old overlay; returning mounts a fresh screen. Network replies from
an earlier account session cannot commit after the reset. The first library load requires Spotify’s
core instead of showing a previous account’s unverified cached library.

The **Search** tab searches your library together with the core's offline index (songs, albums, playlists and
episodes Spotify keeps on the phone); Spotify's catalogue search is not available through the core. **Play next**
appears beside **Add to queue** in song menus, and the devices sheet opens with a volume bar for the device that is
playing. **Offline mode** (Downloads & storage) asks before it turns on. The profile page shows the last known account
at once and keeps looking it up until it is found, and its Connection card lists what the lookup knows, with **Copy
details**; the saved profile is discarded whenever Spotify's login opens.

**About** includes the build commit, host version, Android version, copyable build details,
project/update/issue links, license, credits and account/cache information.

Hold a song in search, a playlist, an album or the queue, or hold the player artwork, and choose
**Download song** (**Download episode** for podcasts). The menu changes to Cancel download or
Remove download as Spotify reports progress. Individual downloads appear with their saved names
and covers in **Downloads & storage** and **Library → Downloaded**. These actions use Spotify’s
offline service and its account eligibility; downloading never likes the song or creates a playlist.

Downloads & storage uses Android’s filesystem byte counts for the app’s volume. Spotify’s raw
storage counters are not displayed as a download byte total until their units are established.

## Preview without Spotify

Run `app/preview/build.sh` to build `dist/spatch-preview.apk`. Install it on an ARM64 Android 10+ phone or emulator with `adb install -r dist/spatch-preview.apk` and open **Spatch Preview**. It uses the same Android views, Rust navigation, and renderer as the patched UI. Sample playback, seeking, and the library work offline.

### Native Mac window

Run `app/preview/mac.sh`, or double-click `app/preview/Spatch Preview.command` in Finder.
It builds `dist/Spatch Preview.app` and opens an interactive desktop window through
[Robolectric's native desktop host](https://robolectric.org/simulator/). You can open that `.app`
directly afterward; rerun the command to rebuild it after source changes.
No browser, Android emulator, virtual device or connected phone is needed.

The host compiles **the actual `SpatchUi.java` and `Audio.java`**, and loads a Mac build of the
same Rust library with its existing `preview` feature. There is no second screen implementation:
changes to the Android UI, icons, palette and Rust preview behavior appear on the next launch.
The small preview activity and offline artwork adapter are shared with the preview APK too.

You need Rust, `protoc`, and JDK 21 (`brew install protobuf openjdk@21`). The Gradle wrapper
downloads its pinned build tools and Robolectric dependencies on first launch. `JAVA_HOME` can
select a different compatible JDK. Closing the preview window quits the desktop host.

Playback, seeking, library browsing, search and queue controls use sample data. Profile and playlist creation/addition use the same JNI contracts with an in-memory preview library. This previews
the shared UI; live Spotify catalog requests, real audio processing and Android system integration
still need the signed Android app. Robolectric's rendering can differ from a physical device.

Run `app/preview/mac.sh --check` for the desktop smoke test. It navigates the shared screen and
writes Settings, creation-menu, equalizer and add-to-playlist screenshots to `app/preview/desktop/build/reports/preview/`. It also checks band editing/save/reset, menu visibility, indicator transitions and native-flow accessibility/Back restoration, searchable playlist targets, and preserving open sheets across inset changes.
See [development notes](../docs/development.md) for source ownership and the full checks.
