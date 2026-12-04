#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
if [[ $# -ne 2 ]]; then
    echo "Usage: $0 <offline-arm64-emulator-serial> /path/to/split_config.arm64_v8a.apk" >&2
    exit 2
fi
serial=$1
app=spatch.orbit
adb_device() { adb -s "$serial" "$@"; }

if [[ $(adb_device shell getprop ro.kernel.qemu | tr -d '\r') != 1 ||
      $(adb_device shell getprop ro.product.cpu.abi | tr -d '\r') != arm64-v8a ]]; then
    echo "Select an ARM64 Android emulator." >&2
    exit 2
fi
if [[ $(adb_device shell settings get global airplane_mode_on | tr -d '\r') != 1 ||
      $(adb_device shell settings get global wifi_on | tr -d '\r') != 0 ]]; then
    echo "Enable airplane mode and disable Wi-Fi on the test emulator." >&2
    exit 2
fi

"$here/build.sh" "$2"
adb_device install -r "$here/../../dist/orbit-host.apk"
played='Orbit played the local test track through AudioTrack'
controls='Orbit (pause|resume|seek) verified'
queue_events='Orbit (queue|skip|automatic advance|queue exhaustion) verified'
repeat_events='Orbit repeat-(one|all) verified'
shuffle_events='Orbit shuffle (on|off) verified'
volume_events='Orbit (volume|mute|unmute) verified'
verified='Both mock accounts verified separate Login5, OAuth and ProductState sessions.'
previous_pid=''
for launch in cold warm cold; do
    if [[ $launch == warm ]]; then
        adb_device shell input keyevent KEYCODE_BACK
    else
        adb_device shell am force-stop "$app"
    fi
    since=$(adb_device shell date '+%s.%3N' | tr -d '\r')
    adb_device shell am start -W -n "$app/.OrbitActivity"
    pid=$(adb_device shell pidof "$app" | tr -d '\r' || true)
    if [[ -z $pid || ( $launch == warm && $pid != "$previous_pid" ) ]]; then
        echo "The $launch launch did not leave the expected Orbit process running." >&2
        exit 1
    fi
    previous_pid=$pid
    for attempt in {1..120}; do
        events=$(adb_device logcat -d -T "$since" --pid="$pid" -s SpatchOrbit AndroidRuntime libc)
        if printf '%s\n' "$events" | grep -Eq 'Orbit bootstrap failed|FATAL EXCEPTION|Fatal signal'; then
            printf '%s\n' "$events" >&2
            exit 1
        fi
        count=$(printf '%s\n' "$events" | grep -Fc "$verified" || true)
        play_count=$(printf '%s\n' "$events" | grep -Fc "$played" || true)
        control_count=$(printf '%s\n' "$events" | grep -Ec "$controls" || true)
        queue_count=$(printf '%s\n' "$events" | grep -Ec "$queue_events" || true)
        repeat_count=$(printf '%s\n' "$events" | grep -Ec "$repeat_events" || true)
        shuffle_count=$(printf '%s\n' "$events" | grep -Ec "$shuffle_events" || true)
        volume_count=$(printf '%s\n' "$events" | grep -Ec "$volume_events" || true)
        if [[ $count == 1 && $play_count == 1 && $control_count == 3 &&
              $queue_count == 4 && $repeat_count == 2 && $shuffle_count == 2 && $volume_count == 3 ]]; then
            break
        fi
        sleep 0.25
    done
    if [[ $count != 1 || $play_count != 1 || $control_count != 3 ||
          $queue_count != 4 || $repeat_count != 2 || $shuffle_count != 2 || $volume_count != 3 ]]; then
        printf '%s\n' "$events" >&2
        echo "The $launch launch did not complete the offline probe." >&2
        exit 1
    fi
    printf '%s\n' "$events" | grep -E -e "$volume_events" -e "$shuffle_events" -e "$repeat_events" -e "$queue_events" -e "$controls" -e "$played" -e 'Successive sessions for ' -e "$verified" | tail -18
done
