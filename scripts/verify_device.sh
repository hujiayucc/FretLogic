#!/usr/bin/env bash
# Run the Android 17 acceptance suite and save the evidence for visual review.
# Usage: scripts/verify_device.sh [output-directory]
set -euo pipefail
export LC_ALL=C
cd "$(dirname "$0")/.."

device=${FRETLOGIC_DEVICE:-127.0.0.1:33445}
package=com.hujiayucc.fretlogic
output=${1:-"build/device-verification/$(date +%Y%m%d-%H%M%S)"}
mkdir -p "$output/screenshots"
output=$(cd "$output" && pwd)
adb connect "$device"
ad=(adb -s "$device")
[[ $("${ad[@]}" get-state 2>/dev/null) == device ]]

device_shell() { "${ad[@]}" shell "$@" | tr -d '\r'; }
fail() { printf '%s\nEvidence: %s\n' "$*" "$output" >&2; exit 1; }
device_wake() {
    device_shell cmd statusbar collapse >/dev/null
    device_shell input keyevent 224
}
run_instrumentation() {
    local duration=$1 log_file=$2
    shift 2
    device_wake
    timeout "$duration" "${ad[@]}" shell am instrument -w "$@" > "$log_file" &
    local instrumentation_pid=$!
    (
        while kill -0 "$instrumentation_pid" 2>/dev/null; do
            if device_shell dumpsys window 2>/dev/null |
                rg -q 'mCurrentFocus=Window\{[^}]*NotificationShade'; then
                device_shell cmd statusbar collapse >/dev/null 2>&1 || true
            fi
            sleep 2
        done
    ) &
    local statusbar_watchdog_pid=$!
    local status=0
    wait "$instrumentation_pid" || status=$?
    kill "$statusbar_watchdog_pid" >/dev/null 2>&1 || true
    wait "$statusbar_watchdog_pid" >/dev/null 2>&1 || true
    return "$status"
}
device_wake

python3 -B scripts/verify_i18n.py | tee "$output/i18n.log"
./gradlew :core:theory:test testDebugUnitTest assembleDebug :app:assembleDebugAndroidTest \
    :core:transcribe:assembleDebugAndroidTest > "$output/build.log" 2>&1 ||
    { tail -40 "$output/build.log"; fail 'Build or unit tests failed'; }
python3 -B scripts/verify_audio.py | tee "$output/wav.log"
apk_path=$(python3 - "$device" <<'PY'
import json
import subprocess
import sys
from pathlib import Path

device = sys.argv[1]
abis = subprocess.check_output(
    ["adb", "-s", device, "shell", "getprop", "ro.product.cpu.abilist"], text=True
).strip().replace("\r", "").split(",")
directory = Path("app/build/outputs/apk/debug")
metadata = json.loads((directory / "output-metadata.json").read_text())
for abi in abis:
    for item in metadata["elements"]:
        if any(f.get("filterType") == "ABI" and f.get("value") == abi for f in item.get("filters", [])):
            apk = directory / item["outputFile"]
            if apk.is_file():
                print(apk)
                raise SystemExit(0)
universal = next((item for item in metadata["elements"] if item.get("type") == "UNIVERSAL"), None)
if universal:
    apk = directory / universal["outputFile"]
    if apk.is_file():
        print(apk)
        raise SystemExit(0)
raise SystemExit("No ABI-compatible or universal Debug APK was produced")
PY
) || fail 'Could not select a device-compatible Debug APK'
transcribe_test_apk=$(python3 <<'PY'
import json
from pathlib import Path

directory = Path("core/transcribe/build/outputs/apk/androidTest/debug")
metadata = json.loads((directory / "output-metadata.json").read_text())
if metadata.get("applicationId") != "com.hujiayucc.fretlogic.core.transcribe.test":
    raise SystemExit("Unexpected transcribe instrumentation application ID")
apk = directory / metadata["elements"][0]["outputFile"]
if not apk.is_file():
    raise SystemExit(f"Missing transcribe instrumentation APK: {apk}")
print(apk)
PY
) || fail 'Could not locate the transcribe instrumentation APK'
"${ad[@]}" install -r "$apk_path"
"${ad[@]}" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
"${ad[@]}" install -r "$transcribe_test_apk"

original_locales=$(device_shell cmd locale get-app-locales "$package" | sed -n 's/.*are \[\(.*\)\]/\1/p' | tr -d ' ')
original_chain=$(device_shell cmd connectivity get-chain3-enabled)
original_network=$(device_shell cmd connectivity get-package-networking-enabled "$package")
baseline=$(device_shell 'date "+%m-%d %H:%M:%S.000"')
device_shell dumpsys activity exit-info "$package" > "$output/exit-before.txt"
changed_network=false
display=$(device_shell dumpsys SurfaceFlinger --display-id | awk '/HWC display 0/{print $2;exit}')
screenshot_args=(-p)
if [[ -n $display ]]; then screenshot_args+=(-d "$display"); fi
dump_path="/data/local/tmp/fretlogic-device-$$.xml"
restore() {
    local code=$?
    trap - EXIT
    set +e
    if "$changed_network"; then
        local permission=true
        if [[ $original_network == *:deny ]]; then permission=false; fi
        device_shell cmd connectivity set-package-networking-enabled "$permission" "$package" >/dev/null
        if [[ $original_chain == chain:disabled ]]; then
            device_shell cmd connectivity set-chain3-enabled false >/dev/null
        fi
    fi
    device_shell cmd statusbar collapse >/dev/null
    if [[ -n $original_locales ]]; then
        device_shell cmd locale set-app-locales "$package" --locales "$original_locales" >/dev/null
    else
        device_shell cmd locale set-app-locales "$package" >/dev/null
    fi
    device_shell rm -f "$dump_path" >/dev/null
    "${ad[@]}" logcat -d -T "$baseline" '*:E' > "$output/logcat-errors.txt"
    "${ad[@]}" logcat -d -b crash -T "$baseline" > "$output/logcat-crash.txt"
    device_shell dumpsys activity exit-info "$package" > "$output/exit-after.txt"
    exit "$code"
}
trap restore EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

launch() {
    device_wake
    device_shell am start -W --activity-clear-top --activity-single-top -n "$package/.MainActivity" \
        --es debug_lang system --es debug_theme default --es debug_dark_mode system "$@" > "$output/launch.log"
    rg -q '^Status: ok' "$output/launch.log" || fail 'Activity did not start'
}

capture() {
    local image="$output/screenshots/$1.png"
    "${ad[@]}" exec-out screencap "${screenshot_args[@]}" > "$image"
    local signature
    signature=$(od -An -tx1 -N8 "$image" | tr -d ' \n')
    [[ $signature == 89504e470d0a1a0a ]] || fail "Invalid screenshot: $image"
}

dump_ui() {
    device_shell uiautomator dump "$dump_path" >/dev/null
    "${ad[@]}" exec-out cat "$dump_path" > "$output/$1.xml"
}

node() {
    python3 - "$output/$1.xml" "$2" "$3" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

from pathlib import Path

# Match Android resources without assuming which translation the device selected.
path, attribute, key = sys.argv[1:]
labels = set()
for strings in Path("app/src/main/res").glob("values*/strings.xml"):
    values = {entry.get("name"): entry.text for entry in ET.parse(strings).findall("string")}
    if key not in values:
        continue
    label = values[key]
    if key == "label_information":
        label = label.replace("%1$s", values["label_degree"])
    if key == "view_fretboard" and attribute == "content-desc":
        label += " Bb"
    labels.add(label)

for item in ET.parse(path).iter('node'):
    if item.get(attribute) in labels and item.get('enabled') == 'true':
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', item.get('bounds', '')))
        if x2 > x1 and y2 > y1:
            print(x1, y1, x2, y2)
            break
else:
    sys.exit(f'Missing enabled UI element: {key}')
PY
}

tap() {
    local x1 y1 x2 y2
    read -r x1 y1 x2 y2 < <(node "$@") || fail "Cannot tap $*"
    device_shell input tap "$(((x1+x2)/2))" "$(((y1+y2)/2))"
}

check_text() { node "$1" text "$2" > /dev/null; }
runner="$package.test/androidx.test.runner.AndroidJUnitRunner"
transcribe_runner=com.hujiayucc.fretlogic.core.transcribe.test/androidx.test.runner.AndroidJUnitRunner
transcribe_test_package=com.hujiayucc.fretlogic.core.transcribe.test
run_instrumentation 240 "$output/transcribe-instrumentation.log" \
    -e notAnnotation androidx.test.filters.LargeTest "$transcribe_runner" ||
    { tail -70 "$output/transcribe-instrumentation.log"; fail 'Transcribe instrumentation did not finish'; }
rg -q '^OK \([1-9][0-9]* tests?\)' "$output/transcribe-instrumentation.log" ||
    { tail -70 "$output/transcribe-instrumentation.log"; fail 'Transcribe instrumentation failed'; }
has_test_fixture() {
    local test_package=$1 fixture=$2
    device_shell run-as "$test_package" test -f "cache/device_test/$fixture" ||
        device_shell run-as "$test_package" test -f "external-cache/device_test/$fixture" ||
        device_shell test -f "/sdcard/Android/data/$test_package/cache/device_test/$fixture"
}
missing_transcribe_fixtures=()
for fixture in solo_3min.wav long_10min.flac htdemucs_6s_qint8.onnx mix_guitar_drums_60s.wav; do
    if ! has_test_fixture "$transcribe_test_package" "$fixture"; then
        missing_transcribe_fixtures+=("$fixture")
    fi
done
if ((${#missing_transcribe_fixtures[@]} == 0)); then
    run_instrumentation 900 "$output/transcribe-large-tests.log" \
        -e annotation androidx.test.filters.LargeTest "$transcribe_runner" ||
        { tail -70 "$output/transcribe-large-tests.log"; fail 'Large transcribe device tests failed'; }
    rg -q '^OK \(3 tests?\)' "$output/transcribe-large-tests.log" ||
        { tail -70 "$output/transcribe-large-tests.log"; fail 'Large transcribe device tests did not complete'; }
else
    printf 'SKIPPED: missing transcribe device fixtures: %s\n' "${missing_transcribe_fixtures[*]}" > "$output/transcribe-large-tests.log"
    cat "$output/transcribe-large-tests.log"
fi
exported_files() {
    device_shell "find /storage/emulated/0/Download -maxdepth 1 -type f -name 'fretlogic-backup*.json'" | sort
}
exported_files > "$output/exports-before.txt"
run_instrumentation 600 "$output/instrumentation.log" \
    -e notAnnotation androidx.test.filters.LargeTest "$runner" ||
    { tail -70 "$output/instrumentation.log"; fail 'Instrumentation did not finish'; }
rg -q '^OK \([1-9][0-9]* tests?\)' "$output/instrumentation.log" ||
    { tail -85 "$output/instrumentation.log"; fail 'Instrumentation failed'; }
rg '^OK ' "$output/instrumentation.log"
if has_test_fixture "$package" solo_3min.wav; then
    run_instrumentation 900 "$output/large-tests.log" \
        -e annotation androidx.test.filters.LargeTest "$runner" ||
        { tail -70 "$output/large-tests.log"; fail 'Large device tests failed'; }
    rg -q '^OK \(1 tests?\)' "$output/large-tests.log" ||
        { tail -70 "$output/large-tests.log"; fail 'Large device tests did not complete'; }
    rg '^OK ' "$output/large-tests.log"
else
    printf '%s\n' 'SKIPPED: missing app device fixture cache/device_test/solo_3min.wav' > "$output/large-tests.log"
    cat "$output/large-tests.log"
fi
read -r marker suffix < <(sed -n 's/^SAF_EXPORT //p' "$output/instrumentation.log") || fail 'Missing backup export marker'
exported_files > "$output/exports-after.txt"
export_file=$(comm -13 "$output/exports-before.txt" "$output/exports-after.txt")
[[ $export_file =~ ^/storage/emulated/0/Download/fretlogic-backup(\ \([0-9]+\))?\.json$ ]] ||
    fail 'Expected one newly exported backup in Downloads'
"${ad[@]}" pull "$export_file" "$output/exported-backup.json" > /dev/null
python3 - "$output/exported-backup.json" "$marker" "$suffix" <<'PY'
import json
import sys

with open(sys.argv[1]) as source:
    backup = json.load(source)
assert backup["schemaVersion"] == 1
assert any(tuning["customName"] == sys.argv[2] and tuning["openMidiNotes"][0] == 39 for tuning in backup["customTunings"])
assert any(quality["suffix"] == sys.argv[3] for quality in backup["customChordQualities"])
print("Verified the custom tuning and chord in the exported SAF file")
PY
device_shell "rm -f '$export_file'"

printf '%s\n' 'Verifying a cold launch with app networking blocked'
[[ $original_chain == chain:enabled || $original_chain == chain:disabled ]] || fail 'Cannot read network firewall state'
[[ $original_network == "$package:allow" || $original_network == "$package:deny" ]] || fail 'Cannot read app network rule'
changed_network=true
device_shell cmd connectivity set-package-networking-enabled false "$package"
device_shell cmd connectivity set-chain3-enabled true
[[ $(device_shell cmd connectivity get-chain3-enabled) == chain:enabled ]]
[[ $(device_shell cmd connectivity get-package-networking-enabled "$package") == "$package:deny" ]]
device_shell am force-stop "$package"
launch
sleep 0.6
capture offline-cold-start
dump_ui offline-cold-start
offline_test="$package.WorkbenchUiTest#fivePagesExposeTheirPrimaryControls"
run_instrumentation 75 "$output/offline.log" -e class "$offline_test" "$runner" ||
    fail 'Offline navigation timed out'
rg -q '^OK \(1 test\)' "$output/offline.log" || fail 'Offline navigation failed'
if [[ $original_chain == chain:disabled ]]; then device_shell cmd connectivity set-chain3-enabled false; fi
if [[ $original_network == "$package:allow" ]]; then device_shell cmd connectivity set-package-networking-enabled true "$package"; fi
changed_network=false

printf '%s\n' 'Capturing tabs with system language and default appearance'
for tab in explorer harmony transpose lab scores; do
    name="default-$tab"
    launch --es debug_tab "$tab" --es debug_key G_MAJOR --es debug_chord C --ei debug_capo 0 \
        --es debug_tuning standard --ez debug_left_handed false
    sleep 0.35
    capture "$name"
    dump_ui "$name"
    case "$tab" in
        explorer) check_text "$name" view_fretboard ;;
        harmony) check_text "$name" label_diatonic ;;
        transpose) check_text "$name" label_template ;;
        lab) check_text "$name" label_play ;;
        scores) check_text "$name" tab_scores ;;
    esac
done

tap default-scores content-desc label_settings
sleep 0.45
capture settings-sheet
device_shell input keyevent KEYCODE_BACK

launch --es debug_tab harmony --es debug_key G_MAJOR
sleep 0.5
dump_ui glossary-entry
read -r x1 y1 x2 y2 < <(node glossary-entry content-desc label_information) || fail 'Glossary control missing'
x=$(((x1+x2)/2))
y=$(((y1+y2)/2))
device_shell input swipe "$x" "$y" "$x" "$y" 700
dump_ui glossary-open
check_text glossary-open gloss_degree
capture glossary-dialog
tap glossary-open text label_done

printf '%s\n' 'Measuring fretboard scrolling and audio lifecycle'
args=(--es debug_tab explorer --es debug_view fretboard --es debug_chord Bb --ei debug_capo 3
    --ez debug_left_handed true)
launch "${args[@]}"
sleep 0.5
capture mirrored-capo-fretboard
dump_ui fretboard
read -r x1 y1 x2 y2 < <(node fretboard content-desc view_fretboard) || fail 'Fretboard missing'
"${ad[@]}" shell dumpsys gfxinfo "$package" reset > /dev/null
middle=$(((y1+y2)/2))
left=$((x1+(x2-x1)/5))
right=$((x2-(x2-x1)/5))
for pass in {1..6}; do
    device_shell "input swipe $left $middle $right $middle 320 && input swipe $right $middle $left $middle 320" >/dev/null
done
"${ad[@]}" shell dumpsys gfxinfo "$package" > "$output/gfxinfo.txt"
"${ad[@]}" shell dumpsys gfxinfo "$package" framestats > "$output/framestats.txt"
python3 - "$output/gfxinfo.txt" <<'PY' | tee "$output/gfx-summary.txt"
import re
import sys

with open(sys.argv[1]) as source:
    data = source.read()
frames = int(re.search(r'Total frames rendered:\s+(\d+)', data)[1])
jank = float(re.search(r'Janky frames:\s+\d+\s+\(([\d.]+)%\)', data)[1])
p95 = int(re.search(r'95th percentile:\s+(\d+)ms', data)[1])
print(f'{frames} frames, {jank:g}% janky, p95 {p95} ms')
if frames < 60 or p95 > 33 or jank > 15:
    sys.exit('Fretboard exceeds the scrolling acceptance budget')
PY

device_shell am force-stop "$package"
args=(--es debug_tab lab --es debug_chord C
    --es debug_tuning standard --ei debug_capo 0 --ez debug_voice_leading true)
launch "${args[@]}"
sleep 0.75
dump_ui audio
check_text audio label_strict_harmony
tap audio text label_play
sleep 0.25
capture strict-tab-playing
pid=$(device_shell pidof "$package")
device_shell dumpsys media.audio_flinger > "$output/audio-playing.txt"
rg -q "TRACK_ADD.*pid=$pid([[:space:]]|$)" "$output/audio-playing.txt" || fail 'App did not start an audio track'
device_shell input keyevent KEYCODE_HOME
for attempt in {1..10}; do
    sleep 0.4
    device_shell dumpsys media.audio_flinger > "$output/audio-background.txt"
    if rg -q "TRACK_REMOVE.*pid=$pid([[:space:]]|$)" "$output/audio-background.txt"; then break; fi
done
rg -q "TRACK_REMOVE.*pid=$pid([[:space:]]|$)" "$output/audio-background.txt" || fail 'App did not release its audio track'

device_shell dumpsys activity exit-info "$package" > "$output/exit-after.txt"
python3 - "$output/exit-before.txt" "$output/exit-after.txt" <<'PY'
import re
import sys

def errors(path):
    with open(path) as source:
        text = source.read()
    return {
        re.sub(r'^\s*ApplicationExitInfo #\d+:\s*', '', line)
        for line in text.splitlines()
        if re.search(r'reason=(?:4|5|6)\b', line)
    }

new = errors(sys.argv[2]) - errors(sys.argv[1])
if new:
    sys.exit('New application crash or ANR:\n' + '\n'.join(sorted(new)))
PY
"${ad[@]}" logcat -d -T "$baseline" -s AndroidRuntime ActivityManager > "$output/lifecycle.log"
if rg -q "(Process:|ANR in) $package([,:[:space:]]|$)" "$output/lifecycle.log"; then
    fail 'App crash or ANR found in logcat'
fi
printf 'Automated checks passed. Screenshots and reports: %s\n' "$output"
