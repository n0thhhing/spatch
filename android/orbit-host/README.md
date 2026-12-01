# Orbit JNI host

This ARM64 Android app loads `liborbit-jni-spotify.so` from Spotify 9.2.0.2053 and starts its native application and pre-login connectivity scopes offline. It uses its own package, `spatch.orbit`, and requires no Spotify installation or account.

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

The activity verifies a local `ServerTimeProvider/serverTime` reply, then opens Orbit's pre-login scope and calls Login5 `authenticate` with `orbit-probe@example.invalid`. The in-process HTTP mock checks Orbit's outbound client ID, device ID, and fixture email before returning a six-digit email challenge. The host decodes the challenge and submits the deliberately invalid fixture code through `codeRequiredProceed`. The mock checks the returned login context and rejects the code. Orbit emits the challenge again with retry count 1.

The host checks that native storage has no current credential and zero saved usernames before the request, after the first challenge, and after the retry. **Orbit Login5 pre-login verified** appears after both native scopes shut down.

The probe derives its test client ID from `spatch.orbit` and generates its own device ID for each run. It simulates reachability inside Orbit solely to exercise the HTTP bridge. Android internet access is absent, and the bridge serves both replies in process. It returns an error for traffic outside the fixture.
