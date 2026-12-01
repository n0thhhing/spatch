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

The activity first verifies a local `ServerTimeProvider/serverTime` Esperanto reply. It then opens Orbit's pre-login connectivity scope and sends an email request for `orbit-probe@example.invalid` to `spotify.authentication.login5.impl.proto.Login5/authenticate` through `getNativeLogin5Transport()`. It checks for `httpTransportError` (reason 4), cancels the stream, and verifies that native credential storage has neither a current credential nor saved usernames, before or after the call. **Orbit Login5 pre-login verified** appears after both scopes shut down.

The probe derives its test client ID from `spatch.orbit` and generates a device ID for each run. It keeps the connectivity manager offline and has no internet permission. Orbit handles the email request locally and reports `http_error_forced_offline` when it reaches the HTTP layer.
