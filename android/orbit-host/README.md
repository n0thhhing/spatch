# Orbit JNI host

This ARM64 Android app loads `liborbit-jni-spotify.so` from Spotify 9.2.0.2053 and starts its native application and opens mock account sessions offline. It uses its own package, `spatch.orbit`, and requires no Spotify installation or account.

Build from the repository root with JDK 21, Python 3, Android SDK platform 35, and Android build tools 36.

```sh
android/orbit-host/build.sh /path/to/split_config.arm64_v8a.apk
```

The build writes `dist/orbit-host.apk` after checking its signature, alignment, ZIP entries, and Orbit library bytes. The library is the sole Spotify input. `jni-abi.tsv` records the JVM names and descriptors Orbit looks up during initialization. The build generates Java declarations from that table and compiles them alongside the host's Java callbacks.

Run the complete verification against an ARM64 emulator with airplane mode enabled and Wi-Fi disabled. The verifier builds and installs the host, then checks two cold launches and one warm launch retained in the same Android process.

```sh
android/orbit-host/verify.sh <emulator-serial> /path/to/split_config.arm64_v8a.apk
```

The activity first verifies a local `ServerTimeProvider/serverTime` reply. It then opens a fresh native application scope for each account while keeping the same Cosmos router, device identity, and credential store. The first account uses `orbit-probe@example.invalid` and fixture code `123456`. The second uses `orbit-switch@example.invalid` and `654321`. Each exchange verifies the mock’s six-digit challenge, the retry after `000000`, and an `AuthenticateSuccess` with its own username and token. The HTTP mock validates the host client and device IDs and receives exactly three requests per account.

Orbit’s OAuth setup receives the synthetic result in memory. The native Esperanto `AccessTokenClient/getToken` reply must match the account’s Login5 token. The host then opens and closes two native sessions for that account. Each checks its canonical username and its own `spatch.host` value. The first account uses `orbit-fixture` and `orbit-fixture-reopened`. The second uses `orbit-fixture-second-account` and `orbit-fixture-second-account-reopened`.

Within each authenticated scope, two Esperanto `ProductState/SubValues` subscriptions receive the session’s product state. The probe releases the first subscription and applies a temporary override to the host-owned key. The second subscription observes the override and its removal. The released callback receives no further events, and `GetValues` confirms the restored value. Both routes return Cosmos 404 before each authenticated scope opens and after it closes.

Orbit’s credential store must have no current credential and zero saved usernames through the exchanges, between sessions and accounts, and after application scope shutdown. The activity reports success after teardown. The host derives its test client ID from `spatch.orbit` and generates its device ID per run. It simulates reachability inside Orbit during each exchange. The APK requests no Android internet permission, and the bridge serves the fixture replies in process.
