#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)

SPOTIFY_VERSION="9.2.0.2053"
SPOTIFY_CODE="148387875"
ORBIT_LIB="lib/arm64-v8a/liborbit-jni-spotify.so"
ORBIT_SHA256="a837f367fb801893eee176c64858371c28222e647db0b865e9cf924d023fbe9e"

template_out=""
version_name="0.1.0"
split_apk=""

while [[ $# -gt 0 ]]; do
    case "$1" in
        --template)
            [[ $# -ge 2 ]] || { echo "Missing output path after --template" >&2; exit 2; }
            template_out=$2
            shift 2
            ;;
        --version-name)
            [[ $# -ge 2 ]] || { echo "Missing version after --version-name" >&2; exit 2; }
            version_name=$2
            shift 2
            ;;
        -*)
            echo "Unknown option: $1" >&2
            exit 2
            ;;
        *)
            [[ -z "$split_apk" ]] || { echo "Unexpected argument: $1" >&2; exit 2; }
            split_apk=$1
            shift
            ;;
    esac
done

if [[ -z "$template_out" && -z "$split_apk" ]] || [[ -n "$template_out" && -n "$split_apk" ]]; then
    echo "Usage: $0 [--version-name <ver>] (/path/to/split_config.arm64_v8a.apk | --template <out.apk>)" >&2
    exit 2
fi

if [[ "$version_name" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+) ]]; then
    version_code=$((10#${BASH_REMATCH[1]} * 10000 + 10#${BASH_REMATCH[2]} * 100 + 10#${BASH_REMATCH[3]}))
else
    version_code=1
fi

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}
jdk=${JAVA_HOME:-/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home}
if [[ -x "$jdk/bin/javac" ]]; then
    export JAVA_HOME="$jdk"
    export PATH="$JAVA_HOME/bin:$PATH"
fi
bt=$(find "$sdk/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -n 1)
android=$(find "$sdk/platforms" -maxdepth 2 -name android.jar | sort -V | tail -n 1)
if [[ ! -x "$bt/aapt2" || -z "$android" || ! -f "$android" ]]; then
    echo "Android build tools and an SDK platform android.jar are required under ANDROID_HOME." >&2
    exit 1
fi

mkdir -p "$repo/dist"
work=$(mktemp -d "$repo/dist/.orbit-host.XXXXXX")
trap 'rm -r "$work"' EXIT
mkdir -p "$work/classes" "$work/assets/spatch"

if [[ -n "$split_apk" ]]; then
    mkdir -p "$work/$(dirname "$ORBIT_LIB")"
    unzip -p "$split_apk" "$ORBIT_LIB" > "$work/$ORBIT_LIB"
    hash=$(shasum -a 256 "$work/$ORBIT_LIB")
    if [[ ${hash%% *} != "$ORBIT_SHA256" ]]; then
        echo "The split must contain the ARM64 Orbit library from Spotify $SPOTIFY_VERSION." >&2
        exit 1
    fi
fi

# The Spatch UI's Rust library, built for the device the way nightly CI builds it. cmake (whisper-rs) can't find the
# NDK through Homebrew's symlink, so the NDK variables carry its real path.
app_lib=assets/spatch/libspatch_app.so
if [[ -n ${SPATCH_APP_SO:-} ]]; then
    cp "$SPATCH_APP_SO" "$work/$app_lib"
else
    ndk=$(readlink -f "${ANDROID_NDK_HOME:-/opt/homebrew/share/android-ndk}")
    (cd "$repo" && ANDROID_NDK_HOME="$ndk" ANDROID_NDK_ROOT="$ndk" ANDROID_NDK="$ndk" CARGO_TARGET_DIR="$repo/target" \
        cargo ndk -t arm64-v8a -P 29 build --release --locked --manifest-path "$repo/crates/core/Cargo.toml")
    cp "$repo/target/aarch64-linux-android/release/libspatch_app.so" "$work/$app_lib"
fi

orbit_manifest=assets/spatch/orbit-lib.txt
printf 'spotify %s %s\nlib %s %s\n' "$SPOTIFY_VERSION" "$SPOTIFY_CODE" "$ORBIT_LIB" "$ORBIT_SHA256" > "$work/$orbit_manifest"

sources=()
python3 "$here/emit-bindings.py" "$here/jni-abi.tsv" "$work/bindings"
# The host's own classes and bindings, the Spatch UI, and compile-only stubs for the Spotify protobuf types
# SpotifyWeb names (its webgate calls fail at runtime here until the host has a webgate of its own).
while IFS= read -r -d '' source; do
    sources+=("$source")
done < <(find "$here/src" "$work/bindings" "$repo/android/ui" -name '*.java' -print0)
stubs="$repo/android/stubs/com/spotify"
stub_sources=("$stubs/playlist4/proto/Playlist4ApiProto.java" "$stubs/searchview/proto/MainViewResponse.java" \
    "$stubs/lyrics/serviceretrofit/proto/v3/LyricsWrapperResponse.java")
libs=$(printf '%s:' "$here"/libs/*.jar)
javac --release 11 -nowarn -cp "$android:$libs" -d "$work/classes" "${sources[@]}" "${stub_sources[@]}"
# The stubs are compile-time only: they must not ship.
rm -r "$work/classes/com/spotify/playlist4" "$work/classes/com/spotify/searchview" "$work/classes/com/spotify/lyrics"
(cd "$work/classes" && jar cf "$work/host.jar" .)
"$bt/d8" --release --min-api 29 --lib "$android" --output "$work" "$work/host.jar" "$here"/libs/*.jar
"$bt/aapt2" compile --dir "$here/res" -o "$work/host-res.zip"
"$bt/aapt2" compile --dir "$repo/android/widget/res" -o "$work/widget-res.zip"
"$bt/aapt2" link -I "$android" --manifest "$here/AndroidManifest.xml" --min-sdk-version 29 \
    --target-sdk-version 35 --version-code "$version_code" --version-name "$version_name" \
    -o "$work/app.apk" "$work/host-res.zip" "$work/widget-res.zip"

if [[ -n "$template_out" ]]; then
    (cd "$work" && zip -q -0 app.apk classes.dex "$app_lib" "$orbit_manifest")
    diff -u <(printf '%s\n' AndroidManifest.xml "$app_lib" "$orbit_manifest" classes.dex resources.arsc) \
        <(unzip -Z1 "$work/app.apk" | grep -v '^res/' | LC_ALL=C sort)
    unzip -Z1 "$work/app.apk" | grep -q '^res/xml/spatch_widget_info\.xml$'
    unzip -Z1 "$work/app.apk" | grep -q '^res/mipmap-anydpi-v26/ic_launcher\.xml$'
    mkdir -p "$(dirname "$template_out")"
    mv "$work/app.apk" "$template_out"
    echo "wrote $template_out"
    exit 0
fi

(cd "$work" && zip -q -0 app.apk classes.dex "$ORBIT_LIB" "$app_lib" "$orbit_manifest")
"$bt/zipalign" -P 16 -f 4 "$work/app.apk" "$work/aligned.apk"

keystore="$HOME/.android/debug.keystore"
if [[ ! -f "$keystore" ]]; then
    mkdir -p "$(dirname "$keystore")"
    keytool -genkeypair -keystore "$keystore" -storepass android -keypass android -alias androiddebugkey \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi
"$bt/apksigner" sign --ks "$keystore" --ks-key-alias androiddebugkey --ks-pass pass:android \
    --v1-signing-enabled false --v4-signing-enabled false --out "$work/orbit-host.apk" "$work/aligned.apk"
"$bt/apksigner" verify "$work/orbit-host.apk"
"$bt/zipalign" -c -P 16 4 "$work/orbit-host.apk"
diff -u <(printf '%s\n' AndroidManifest.xml "$app_lib" "$orbit_manifest" classes.dex "$ORBIT_LIB" resources.arsc) \
    <(unzip -Z1 "$work/orbit-host.apk" | grep -v '^res/' | LC_ALL=C sort)
unzip -Z1 "$work/orbit-host.apk" | grep -q '^res/xml/spatch_widget_info\.xml$'
unzip -Z1 "$work/orbit-host.apk" | grep -q '^res/mipmap-anydpi-v26/ic_launcher\.xml$'
cmp "$work/$ORBIT_LIB" <(unzip -p "$work/orbit-host.apk" "$ORBIT_LIB")

out="$repo/dist/orbit-host.apk"
mv "$work/orbit-host.apk" "$out"
echo "wrote $out"
