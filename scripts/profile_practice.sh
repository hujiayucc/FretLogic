#!/usr/bin/env bash
# Install debug APKs on an already connected test device. Never clear app storage.
set -eu
cd "$(dirname "$0")/.."
out=build/practice-profile
mkdir -p "$out"
label=${1:-sample}
pkg=com.hujiayucc.fretlogic
ad=(adb)
if [[ -n ${FRETLOGIC_DEVICE:-} ]]; then ad+=(-s "$FRETLOGIC_DEVICE"); fi
abi=$("${ad[@]}" shell getprop ro.product.cpu.abi | tr -d '\r')
"${ad[@]}" install -r "app/build/outputs/apk/debug/app-$abi-debug.apk"
"${ad[@]}" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
"${ad[@]}" shell input keyevent 224
"${ad[@]}" shell am instrument -w -e profile true -e class "$pkg.PracticePerformanceTest" \
  "$pkg.test/androidx.test.runner.AndroidJUnitRunner" > "$out/$label.log"
grep 'OK (1 test)' "$out/$label.log" || { tail -18 "$out/$label.log"; exit 1; }
"${ad[@]}" exec-out run-as "$pkg" cat cache/practice.csv > "$out/$label.csv"
test "$(wc -l < "$out/$label.csv")" -eq 43
echo "$out/$label.csv"
