#!/usr/bin/env bash
# Performance helpers for a real Android TV over adb.
#
#   scripts/perf.sh install            # build, install and precompile the release APK (profileable)
#   scripts/perf.sh run [channel]      # launch the chat test screen on a channel
#   scripts/perf.sh hud [seconds]      # capture the PerfHud CSV from logcat (default 120 s)
#   scripts/perf.sh trace [seconds]    # record a Perfetto trace (default 20 s) into ./traces
#   scripts/perf.sh meminfo            # dumpsys meminfo snapshot
#
# Connect to the TV first:  adb connect <tv-ip>:5555
set -euo pipefail
cd "$(dirname "$0")/.."

PKG=io.github.ttvclient
ACT=$PKG/io.github.ttvclient.app.MainActivity
mkdir -p traces

case "${1:-}" in
  install)
    ./gradlew :app:assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk
    # adb installs leave the app interpreted until the TV idles, which inflates CPU measurements.
    # Write the baseline profile now and compile with it.
    adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE \
      -n $PKG/androidx.profileinstaller.ProfileInstallReceiver
    adb shell cmd package compile -m speed-profile -f $PKG
    ;;
  run)
    adb shell am force-stop $PKG
    adb shell am start -n $ACT --es channel "${2:-ohnepixel}"
    ;;
  hud)
    secs=${2:-120}
    out=traces/perfhud-$(date +%Y%m%d-%H%M%S).csv
    adb logcat -c
    echo "Capturing PerfHud for ${secs}s -> $out"
    adb logcat -v raw -s PerfHud:I > "$out.raw" &
    pid=$!
    sleep "$secs"
    kill "$pid" 2>/dev/null || true
    grep '^csv,' "$out.raw" > "$out" || true
    rm -f "$out.raw"
    echo "rows: $(wc -l < "$out")"
    ;;
  trace)
    secs=${2:-20}
    remote=/data/misc/perfetto-traces/ttv.pftrace
    adb shell perfetto -o $remote -t "${secs}s" --app $PKG \
      sched freq idle gfx view input dalvik am wm memory
    out=traces/ttv-$(date +%Y%m%d-%H%M%S).pftrace
    adb pull $remote "$out"
    echo "Open $out at https://ui.perfetto.dev"
    ;;
  meminfo)
    adb shell dumpsys meminfo $PKG
    ;;
  *)
    sed -n '2,10p' "$0"
    exit 1
    ;;
esac
