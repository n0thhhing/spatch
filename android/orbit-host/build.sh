#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
if [[ $# -ne 1 ]]; then
    echo "Usage: $0 /path/to/split_config.arm64_v8a.apk" >&2
    exit 2
fi

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}
jdk=${JAVA_HOME:-/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home}
if [[ -x "$jdk/bin/javac" ]]; then
    export JAVA_HOME="$jdk"
    export PATH="$JAVA_HOME/bin:$PATH"
fi
bt=$(find "$sdk/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -n 1)
android="$sdk/platforms/android-35/android.jar"
if [[ ! -x "$bt/aapt2" || ! -f "$android" ]]; then
    echo "Android build tools and SDK platform 35 are required under ANDROID_HOME." >&2
    exit 1
fi

mkdir -p "$repo/dist"
work=$(mktemp -d "$repo/dist/.orbit-host.XXXXXX")
trap 'rm -r "$work"' EXIT
lib=lib/arm64-v8a/liborbit-jni-spotify.so
mkdir -p "$work/$(dirname "$lib")" "$work/classes"
unzip -p "$1" "$lib" > "$work/$lib"
hash=$(shasum -a 256 "$work/$lib")
if [[ ${hash%% *} != a837f367fb801893eee176c64858371c28222e647db0b865e9cf924d023fbe9e ]]; then
    echo "The split must contain the ARM64 Orbit library from Spotify 9.2.0.2053." >&2
    exit 1
fi

sources=()
python3 "$here/emit-bindings.py" "$here/jni-abi.tsv" "$work/bindings"
while IFS= read -r -d '' source; do
    sources+=("$source")
done < <(find "$here/src" "$work/bindings" -name '*.java' -print0)
dependencies="$repo/dist/orbit-dependencies"
mkdir -p "$dependencies"
dependency() {
    local artifact=$1 expected=$2 path="$dependencies/${1##*/}" digest
    if [[ -f "$path" ]]; then
        digest=$(shasum -a 256 "$path")
        if [[ ${digest%% *} == "$expected" ]]; then
            printf '%s\n' "$path"
            return
        fi
    fi
    curl --fail --silent --show-error --location --max-time 60 \
        "https://repo.maven.apache.org/maven2/$artifact" --output "$work/${1##*/}"
    digest=$(shasum -a 256 "$work/${1##*/}")
    if [[ ${digest%% *} != "$expected" ]]; then
        echo "Checksum mismatch for $artifact" >&2
        return 1
    fi
    mv "$work/${1##*/}" "$path"
    printf '%s\n' "$path"
}
rxjava=$(dependency io/reactivex/rxjava3/rxjava/3.1.8/rxjava-3.1.8.jar \
    6890becbd4646347928746a4421cc559fca9f34d06ef2a7a947bd7adf7473246)
reactive_streams=$(dependency org/reactivestreams/reactive-streams/1.0.4/reactive-streams-1.0.4.jar \
    f75ca597789b3dac58f61857b9ac2e1034a68fa672db35055a8fb4509e325f28)
reactive_jars=("$rxjava" "$reactive_streams")
reactive_classpath=$(printf ':%s' "${reactive_jars[@]}")
javac --release 11 -cp "$android$reactive_classpath" -d "$work/classes" "${sources[@]}"
(cd "$work/classes" && jar cf "$work/host.jar" .)
"$bt/d8" --release --min-api 29 --lib "$android" --output "$work" "$work/host.jar" "${reactive_jars[@]}"
"$bt/aapt2" link -I "$android" -A "$here/assets" --manifest "$here/AndroidManifest.xml" --min-sdk-version 29 \
    --target-sdk-version 35 --version-code 1 --version-name 0.1 -o "$work/app.apk"
(cd "$work" && zip -q -0 app.apk classes.dex "$lib")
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
diff -u <(printf '%s\n' AndroidManifest.xml assets/orbit-high-tone.mp3 assets/orbit-tone.mp3 classes.dex "$lib" resources.arsc) \
    <(unzip -Z1 "$work/orbit-host.apk" | LC_ALL=C sort)
cmp "$work/$lib" <(unzip -p "$work/orbit-host.apk" "$lib")

out="$repo/dist/orbit-host.apk"
mv "$work/orbit-host.apk" "$out"
echo "wrote $out"
