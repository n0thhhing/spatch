# Orbit JNI host

This ARM64 Android app loads `liborbit-jni-spotify.so` from Spotify 9.2.0.2053 and starts its native application scope offline. It uses its own package, `spatch.orbit`, and requires no Spotify installation or account.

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

The activity shows **Orbit application scope verified** after reading the native cache ID and salt, checking that Orbit created its server-time transport, and tearing down the scope on the native core thread. Only the lengths of the cache values are logged. Storage lives in the host's app-private directories. Java callbacks outside the bootstrap path generally throw until implemented. The probe does not sign in, contact a Spotify service, or play audio.
