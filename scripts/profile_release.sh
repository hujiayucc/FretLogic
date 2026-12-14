#!/usr/bin/env bash
# Usage: bash scripts/profile_release.sh baseline|after|soak|smoke
set -euo pipefail
cd "$(dirname "$0")/.."
label=${1:-after}
case "$label" in
    baseline|after) seconds=30 repeats=3 duration=1350 soak=false expected=42 ;;
    smoke) seconds=2 repeats=1 duration=100 soak=false expected=14 ;;
    soak) seconds=30 repeats=1 duration=640 soak=true expected=20 ;;
    *) exit 2 ;;
esac
out=build/practice-profile
mkdir -p "$out"
pkg=com.hujiayucc.fretlogic.profile
ad=(adb)
if [[ -n ${FRETLOGIC_DEVICE:-} ]]; then ad+=(-s "$FRETLOGIC_DEVICE"); fi
abi=$("${ad[@]}" shell getprop ro.product.cpu.abi | tr -d '\r')
if [[ ${PROFILE_INSTALLED:-0} != 1 ]]; then
    "${ad[@]}" install -r "app/build/outputs/apk/profile/app-$abi-profile.apk"
fi
"${ad[@]}" shell input keyevent 224
"${ad[@]}" shell -T 'echo $$ >&2; exec perfetto --txt -c - -o -' \
    >"$out/$label.trace" 2>"$out/$label.perfetto.log" <<CONFIG &
buffers { size_kb: 65536 fill_policy: RING_BUFFER }
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
duration_ms: ${duration}000
CONFIG
trace=$!
finish_profile_trace() {
    if [[ -n ${logger:-} ]]; then kill "$logger" 2>/dev/null || true; fi
    if kill -0 "$trace" 2>/dev/null; then
        remote_pid=$(head -1 "$out/$label.perfetto.log" | tr -d '\r')
        if [[ "$remote_pid" =~ ^[0-9]+$ ]]; then
            "${ad[@]}" shell "if [ \"\$(cat /proc/$remote_pid/comm)\" = perfetto ]; then kill -INT $remote_pid; fi" || true
        fi
    fi
}
trap finish_profile_trace EXIT
sleep 2
"${ad[@]}" shell am start -S -W -n "$pkg/com.hujiayucc.fretlogic.ProfileActivity" \
    --ei seconds "$seconds" --ei repeats "$repeats" --ez soak "$soak" >"$out/$label.start"
pid=$("${ad[@]}" shell pidof "$pkg" | tr -d '\r')
test -n "$pid"
echo "$pid" >"$out/$label.pid"
# Stream continuously. Some devices keep only a few minutes of logs.
"${ad[@]}" logcat --pid="$pid" -v raw FretProfile:I '*:S' >"$out/$label.log" &
logger=$!
for ((i=0; i<duration+15; i+=5)); do
    grep -E '^(seconds,|[0-9]+,)' "$out/$label.log" >"$out/$label.csv" || true
    if grep -q '^failed' "$out/$label.log"; then tail -10 "$out/$label.log"; exit 1; fi
    if grep -q '^done' "$out/$label.log"; then break; fi
    sleep 5
done
test "$(wc -l < "$out/$label.csv")" -eq $((expected+1))
wait "$trace"
test -s "$out/$label.trace"
python3 -B scripts/profile_frames.py "$out/$label"
