# Orbit JNI host

This ARM64 Android app loads `liborbit-jni-spotify.so` from Spotify 9.2.0.2053 and starts its native application and opens mock account sessions offline. It uses its own package, `spatch.orbit`, and requires no Spotify installation or account.

Build from the repository root with JDK 21, Python 3, Android SDK platform 35, and Android build tools 36.

```sh
android/orbit-host/build.sh /path/to/split_config.arm64_v8a.apk
```

The build writes `dist/orbit-host.apk` after checking its signature, alignment, ZIP entries, and Orbit library bytes. The library is the sole Spotify input. The host build caches checksum-pinned RxJava and Reactive Streams dependencies from Maven Central. `jni-abi.tsv` records the JVM names and descriptors Orbit looks up during initialization. The build generates Java declarations from that table and compiles them alongside the host's Java callbacks.

Run the complete verification against an ARM64 emulator with airplane mode enabled and Wi-Fi disabled. The verifier builds and installs the host, then checks two cold launches and one warm launch retained in the same Android process.

```sh
android/orbit-host/verify.sh <emulator-serial> /path/to/split_config.arm64_v8a.apk
```

The activity first verifies a local `ServerTimeProvider/serverTime` reply. It then opens a fresh native application scope for each account while keeping the same Cosmos router, device identity, and credential store. The first account uses `orbit-probe@example.invalid` and fixture code `123456`. The second uses `orbit-switch@example.invalid` and `654321`. Each exchange verifies the mock’s six-digit challenge, the retry after `000000`, and an `AuthenticateSuccess` with its own username and token. The HTTP mock validates the host client and device IDs and receives exactly three requests per account.

Orbit’s OAuth setup receives the synthetic result in memory. The native Esperanto `AccessTokenClient/getToken` reply must match the account’s Login5 token. The host then opens and closes two native sessions for that account. Each checks its canonical username and its own `spatch.host` value. The first account uses `orbit-fixture` and `orbit-fixture-reopened`. The second uses `orbit-fixture-second-account` and `orbit-fixture-second-account-reopened`.

Within each authenticated scope, two Esperanto `ProductState/SubValues` subscriptions receive the session’s product state. The probe releases the first subscription and applies a temporary override to the host-owned key. The second subscription observes the override and its removal. The released callback receives no further events, and `GetValues` confirms the restored value. Both routes return Cosmos 404 before each authenticated scope opens and after it closes.

Orbit’s credential store must have no current credential and zero saved usernames through the exchanges, between sessions and accounts, and after application scope shutdown. The activity reports success after teardown. The host derives its test client ID from `spatch.orbit` and generates its device ID per run. It simulates reachability inside Orbit during each exchange. The APK requests no Android internet permission, and the bridge serves the fixture replies in process.

## Offline native playback

The first mock session indexes two original four-second MP3 fixtures through Orbit’s `LocalFiles` service. The probe plays Tone (440 Hz), adds HighTone (880 Hz) through native `AddToQueue`, and checks the upcoming and previous entries with `GetQueue`. Next and Previous select each fixture in turn. The probe resumes through Orbit if Previous lands paused. It measures each tone in the PCM that reaches AudioTrack to confirm the track changes. The verifier observes native player state and requires AudioTrack to hold its position during pause and advance after resume. It seeks to 2 seconds and back to the beginning, checking the native reported position and the decoder’s selected MP3 sample in each direction. After the rewind, the probe queues HighTone again and lets both tracks finish. It verifies automatic consumption of HighTone and measures three more seconds of HighTone audio after identifying its frequency. When the queue runs out, Orbit returns to Tone paused. The probe checks that the explicit queue is empty and the AudioTrack playback head stays still before releasing the playback scope.

The repeat probe plays a two-track context and reads back Orbit’s repeat options. It seeks near each track’s end to shorten the test, then waits for natural transitions. Repeat-one restarts Tone with a new playback ID and more 440 Hz output. Repeat-all plays Tone, advances to HighTone, and wraps to Tone. The probe verifies both tones at the output and clears repeat mode before teardown.

The shuffle probe starts from HighTone at the end of that context. Enabling shuffle moves Tone from history into the upcoming queue and Orbit advances to it. Disabling shuffle restores Tone followed by HighTone. The probe checks Orbit’s reported mode, the queue order, and the audible track after each natural transition.

The native volume probe sends `ConnectVolumeService/VolumeSet` while HighTone is playing. It checks Android’s acceptance of quarter gain, half gain, zero gain, and restoration of half gain. The playback head must keep advancing through mute and unmute. The probe restores the original gain before teardown.

Regenerate the local fixtures with FFmpeg from the repository root.

```sh
ffmpeg -f lavfi -i 'sine=frequency=440:sample_rate=44100:duration=4' \
  -c:a libmp3lame -b:a 64k -metadata title=Tone -metadata artist=Spatch -metadata album=Fixture \
  android/orbit-host/assets/orbit-tone.mp3
ffmpeg -f lavfi -i 'sine=frequency=880:sample_rate=44100:duration=4' \
  -c:a libmp3lame -b:a 64k -metadata title=HighTone -metadata artist=Spatch -metadata album=Fixture \
  android/orbit-host/assets/orbit-high-tone.mp3
```

## Live browser playback

The live harness runs in Chrome on an internet-connected ARM64 emulator with protected playback support. It signs in through the registered Spotify Developer app with Authorization Code with PKCE and uses Spotify’s Web Playback SDK to create an emulator playback device. The browser loads the SDK from Spotify at runtime. The Android APK remains the offline JNI probe.

Enable Web API and Web Playback SDK for the developer app and register `http://127.0.0.1:43877/callback` as a redirect URI. Playback requires a Spotify Premium account. In Development Mode, Spotify also requires active Premium for the app owner and limits access to the app’s allowed users. [Spotify app settings](https://developer.spotify.com/documentation/web-api/concepts/apps) · [Development Mode](https://developer.spotify.com/documentation/web-api/concepts/quota-modes) · [Web Playback SDK](https://developer.spotify.com/documentation/web-playback-sdk)

Start the loopback server with the app’s public Client ID, then forward the same port from the emulator and open the page in Chrome.

```sh
ORBIT_SPOTIFY_CLIENT_ID=<public-client-id> python3 android/orbit-host/live/serve.py
```

```sh
adb -s <emulator-serial> reverse tcp:43877 tcp:43877
adb -s <emulator-serial> shell am start -a android.intent.action.VIEW -d http://127.0.0.1:43877/ -p com.android.chrome
```

Sign in on Spotify’s page, return to Orbit, and connect the browser. Enter a Spotify track link or URI and tap **Play on this device**. The track and advancing position show the SDK’s actual playback state. OAuth tokens stay in browser memory during the session. The loopback server serves the page and public app configuration, with request logging disabled for the callback.

Run the authorization tests with `node --test android/orbit-host/live/auth.test.mjs`.
