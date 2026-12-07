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

python3 -B scripts/verify_i18n.py | tee "$output/i18n.log"
./gradlew :core:theory:test testDebugUnitTest assembleDebug :app:assembleDebugAndroidTest > "$output/build.log" 2>&1 ||
    { tail -40 "$output/build.log"; fail 'Build or unit tests failed'; }
python3 -B scripts/verify_audio.py | tee "$output/wav.log"
"${ad[@]}" install -r app/build/outputs/apk/debug/app-debug.apk
"${ad[@]}" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

original_locales=$(device_shell cmd locale get-app-locales "$package" | sed -n 's/.*are \[\(.*\)\]/\1/p' | tr -d ' ')
original_night=$(device_shell cmd uimode night | sed -n 's/^Night mode: //p')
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
    if [[ -n $original_night ]] && [[ $(device_shell cmd uimode night) != "Night mode: $original_night" ]]; then
        device_shell cmd uimode night "$original_night" >/dev/null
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
    device_shell am start -W --activity-clear-top --activity-single-top -n "$package/.MainActivity" "$@" > "$output/launch.log"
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

path, attribute, label = sys.argv[1:]
for item in ET.parse(path).iter('node'):
    if item.get(attribute) == label and item.get('enabled') == 'true':
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', item.get('bounds', '')))
        if x2 > x1 and y2 > y1:
            print(x1, y1, x2, y2)
            break
else:
    sys.exit(f'Missing enabled UI element: {label}')
PY
}

tap() {
    local x1 y1 x2 y2
    read -r x1 y1 x2 y2 < <(node "$@") || fail "Cannot tap $*"
    device_shell input tap "$(((x1+x2)/2))" "$(((y1+y2)/2))"
}

check_text() { node "$1" text "$2" > /dev/null; }
tap_desc_tile() {
    local xml=$1 label=$2 x y
    read -r x y < <(python3 - "$output/$xml.xml" "$label" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
def find_parent(parent):
    for child in parent:
        if child.tag == 'node' and child.get('content-desc') == sys.argv[2]:
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', parent.get('bounds', '')))
            print((x1+x2)//2, (y1+y2)//2)
            return True
        if find_parent(child):
            return True
    return False

if not find_parent(root):
    for node in root.iter('node'):
        if node.get('content-desc') == sys.argv[2]:
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds', '')))
            print((x1+x2)//2, (y1+y2)//2)
            break
    else:
        sys.exit(1)
PY
) || fail "Missing Quick Settings tile: $label"
    device_shell input tap "$x" "$y"
}

runner="$package.test/androidx.test.runner.AndroidJUnitRunner"
exported_files() {
    device_shell "find /storage/emulated/0/Download -maxdepth 1 -type f -name 'fretlogic-backup*.json'" | sort
}
exported_files > "$output/exports-before.txt"
timeout 180 "${ad[@]}" shell am instrument -w "$runner" > "$output/instrumentation.log" ||
    { tail -70 "$output/instrumentation.log"; fail 'Instrumentation did not finish'; }
rg -q '^OK \([0-9]+ tests\)' "$output/instrumentation.log" ||
    { tail -85 "$output/instrumentation.log"; fail 'Instrumentation failed'; }
rg '^OK ' "$output/instrumentation.log"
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
timeout 75 "${ad[@]}" shell am instrument -w -e class "$offline_test" "$runner" > "$output/offline.log" ||
    fail 'Offline navigation timed out'
rg -q '^OK \(1 test\)' "$output/offline.log" || fail 'Offline navigation failed'
if [[ $original_chain == chain:disabled ]]; then device_shell cmd connectivity set-chain3-enabled false; fi
if [[ $original_network == "$package:allow" ]]; then device_shell cmd connectivity set-package-networking-enabled true "$package"; fi
changed_network=false

printf '%s\n' 'Capturing themes, appearances, locales and tabs'
for theme in classic liquid_glass cyber_neon industrial_mono dynamic_monet; do
    for appearance in dark light; do
        for language in en zh-Hans zh-Hant ja es ko system; do
            for tab in explorer harmony transpose lab; do
                name="$theme-$appearance-$language-$tab"
                args=(--es debug_theme "$theme" --es debug_dark_mode "$appearance" --es debug_lang "$language"
                    --es debug_tab "$tab" --es debug_key G_MAJOR --es debug_chord C --ei debug_capo 0
                    --es debug_tuning standard --ez debug_left_handed false)
                launch "${args[@]}"
                sleep 0.35
                capture "$name"
                if [[ $theme == classic && $appearance == light ]]; then
                    dump_ui "$name"
                    case "$language:$tab" in
                        en:explorer) check_text "$name" Fretboard ;;
                        en:harmony) check_text "$name" 'Diatonic chords' ;;
                        en:transpose) check_text "$name" Template ;;
                        en:lab) check_text "$name" Play ;;
                        zh-Hans:*) check_text "$name" 谱面 ;;
                        zh-Hant:*) check_text "$name" 譜面 ;;
                        ja:*) check_text "$name" タブ譜 ;;
                        es:*) check_text "$name" Tablatura ;;
                        ko:*) check_text "$name" 타브 ;;
                        system:*) [[ $(device_shell cmd locale get-app-locales "$package") == *'are []' ]] ;;
                    esac
                fi
            done
        done
        printf '%s %s: 28 screenshots\n' "$theme" "$appearance"
    done
done

device_shell cmd uimode night no > /dev/null
launch --es debug_theme liquid_glass --es debug_dark_mode system --es debug_lang en --es debug_chord C
sleep 0.5
capture system-appearance-no
dimensions=$(device_shell wm size | tail -1 | awk '{print $NF}')
[[ $dimensions =~ ^([0-9]+)x([0-9]+)$ ]] || fail 'Cannot determine Quick Settings gesture bounds'
shade_x=$((BASH_REMATCH[1] * 4 / 5))
shade_y=$((BASH_REMATCH[2] / 2))
for appearance in yes no; do
    device_shell input swipe "$shade_x" 2 "$shade_x" "$shade_y" 400
    sleep 0.55
    dump_ui "quick-settings-$appearance"
    label='Dark mode'
    if node "quick-settings-$appearance" content-desc '深色模式' >/dev/null 2>&1; then label='深色模式'
    elif node "quick-settings-$appearance" content-desc 'Dark mode' >/dev/null 2>&1; then label='Dark mode'
    elif node "quick-settings-$appearance" content-desc 'Dark theme' >/dev/null 2>&1; then label='Dark theme'
    else fail 'Dark theme tile is missing from Quick Settings'; fi
    tap_desc_tile "quick-settings-$appearance" "$label"
    device_shell cmd statusbar collapse
    sleep 0.6
    [[ $(device_shell cmd uimode night) == "Night mode: $appearance" ]] || fail 'Quick Settings did not change system night mode'
    if [[ $appearance == yes ]]; then
        capture system-appearance-yes
        dump_ui settings-entry
        tap settings-entry content-desc Settings
        sleep 0.45
        capture settings-sheet
        device_shell input keyevent KEYCODE_BACK
    else
        capture system-appearance-restored
    fi
done

launch --es debug_tab harmony --es debug_key G_MAJOR --es debug_theme liquid_glass --es debug_dark_mode dark --es debug_lang en
sleep 0.5
dump_ui glossary-entry
read -r x1 y1 x2 y2 < <(node glossary-entry content-desc 'About Degree') || fail 'Glossary control missing'
x=$(((x1+x2)/2))
y=$(((y1+y2)/2))
device_shell input swipe "$x" "$y" "$x" "$y" 700
dump_ui glossary-open
check_text glossary-open 'A degree names a chord by its position in the key. I is the first degree and V is the fifth.'
capture glossary-dialog
tap glossary-open text Done

printf '%s\n' 'Measuring fretboard scrolling and audio lifecycle'
args=(--es debug_tab explorer --es debug_view fretboard --es debug_chord Bb --ei debug_capo 3
    --es debug_theme classic --es debug_dark_mode light --es debug_lang en --ez debug_left_handed true)
launch "${args[@]}"
sleep 0.5
capture mirrored-capo-fretboard
dump_ui fretboard
read -r x1 y1 x2 y2 < <(node fretboard content-desc 'Fretboard Bb') || fail 'Fretboard missing'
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
args=(--es debug_tab lab --es debug_chord C --es debug_lang en --es debug_dark_mode light
    --es debug_theme classic --es debug_tuning standard --ei debug_capo 0 --ez debug_voice_leading true)
launch "${args[@]}"
sleep 0.75
dump_ui audio
check_text audio 'Strict harmony'
tap audio text Play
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
