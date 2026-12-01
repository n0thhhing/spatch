# Orbit JNI host

This ARM64 Android app loads `liborbit-jni-spotify.so` from Spotify 9.2.0.2053 and starts its native application and opens a fixture session offline. It uses its own package, `spatch.orbit`, and requires no Spotify installation or account.

Build from the repository root with JDK 21, Python 3, Android SDK platform 35, and Android build tools 36.

```sh
android/orbit-host/build.sh /path/to/split_config.arm64_v8a.apk
```

The build writes `dist/orbit-host.apk` after checking its signature, alignment, ZIP entries, and Orbit library bytes. The library is the sole Spotify input. `jni-abi.tsv` records the JVM names and descriptors Orbit looks up during initialization. The build generates Java declarations from that table and compiles them alongside the host's Java callbacks.

On an ARM64 emulator, replace `<emulator-serial>` with its ADB serial.

```sh
adb -s <emulator-serial> install -r dist/orbit-host.apk
adb -s <emulator-serial> shell am start -W -n spatch.orbit/.OrbitActivity
```

The activity verifies a local `ServerTimeProvider/serverTime` reply, then opens Orbit's pre-login scope and calls Login5 `authenticate` with `orbit-probe@example.invalid`. The in-process HTTP mock checks Orbit's outbound client ID, device ID, and fixture email before returning a six-digit email challenge. The host submits `000000` through `codeRequiredProceed`. After the mock rejects it, Orbit reissues the challenge with retry count 1. The host submits the fixture code `123456` against that challenge and verifies an `AuthenticateSuccess` with the fixture username and access token on the original stream.

The host passes the synthetic token and credential blob to Orbit’s OAuth setup in memory. It then calls `spotify.authentication.login5.impl.proto.AccessTokenClient/getToken` over the native Esperanto transport and compares the reply with the Login5 token. The HTTP mock still sees exactly three requests.

The host opens two successive native sessions on the same router using the verified mock Login5 result. It supplies `spatch.host=orbit-fixture` to the first session and `spatch.host=orbit-fixture-reopened` to the second. The probe verifies that each session reports the canonical username `orbit-mock-user` and attaches an authenticated scope to it. That scope registers the Esperanto `ProductState` service on the native Cosmos router. In each session, two `SubValues` subscriptions first receive that session’s own `spatch.host` value. The probe releases the first subscription and applies a temporary override to the host-owned key. The second subscription receives the override and the restored value when the override is removed. The released callback stays quiet, and `GetValues` confirms the restored value. On the same router, both routes return Cosmos 404 before the authenticated scope is created and after it is destroyed.

The host checks that native storage has no current credential and zero saved usernames before the request, after each challenge, after Login5 success, before and after the product state checks, between the two sessions, and after the authenticated session and application scopes shut down. The activity reports success after teardown.

The probe derives its test client ID from `spatch.orbit` and generates its own device ID for each run. It simulates reachability inside Orbit solely to exercise the HTTP bridge. Android internet access is absent, and the bridge serves all three replies in process. It returns an error for traffic outside the fixture.
