#!/usr/bin/env bash
set -euo pipefail

results="${RUNNER_TEMP:?}/tcl-android-fixtures"
mkdir -p "$results"
report() { printf '%s\n' "$*" | tee "$results/status.txt" >> "${GITHUB_STEP_SUMMARY:?}"; }
export ANDROID_USER_HOME="$RUNNER_TEMP/tcl-android-user"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"

if [[ ! -e /dev/kvm ]]; then
    report 'Android TV fixtures unavailable: the GitHub runner has no /dev/kvm.'
    exit 0
fi
sudo chmod a+rw /dev/kvm
if ! "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" 'emulator' 'system-images;android-36;android-tv;x86_64' \
    > "$results/sdk.log" 2>&1; then
    report 'Android TV fixtures unavailable: sdkmanager could not install the Android TV image. See sdk.log.'
    exit 0
fi
if ! "$ANDROID_HOME/emulator/emulator" -accel-check > "$results/acceleration.log" 2>&1; then
    report 'Android TV fixtures unavailable: emulator -accel-check failed. See acceleration.log.'
    exit 0
fi
printf 'no\n' | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd \
    -n c11_test_tv -k 'system-images;android-36;android-tv;x86_64' -d tv_1080p \
    -p "$ANDROID_AVD_HOME/c11_test_tv.avd"
"$ANDROID_HOME/emulator/emulator" -list-avds > "$results/avds.log" 2>&1
if ! grep -Fxq c11_test_tv "$results/avds.log"; then
    report 'Android TV fixtures unavailable: the emulator could not locate the created AVD. See avds.log.'
    exit 0
fi
"$ANDROID_HOME/platform-tools/adb" start-server
"$ANDROID_HOME/emulator/emulator" -avd c11_test_tv -port 5554 \
    -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu swiftshader -memory 2304 -cores 2 \
    > "$results/emulator.log" 2>&1 &
emulator_pid=$!
trap 'kill "$emulator_pid" 2>/dev/null || true' EXIT
adb=("$ANDROID_HOME/platform-tools/adb" -s emulator-5554)
booted=false
for _ in {1..50}; do
    if [[ "$("${adb[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]; then
        booted=true
        break
    fi
    if ! kill -0 "$emulator_pid" 2>/dev/null; then break; fi
    sleep 5
done
if [[ "$booted" != true ]]; then
    "${adb[@]}" devices -l > "$results/adb.log" 2>&1 || true
    report 'Android TV fixtures unavailable: emulator boot did not finish within the runner limit. See emulator.log and adb.log.'
    exit 0
fi

for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
    "${adb[@]}" shell settings put global "$setting" 0
done
"${adb[@]}" shell input keyevent KEYCODE_WAKEUP
"${adb[@]}" shell wm dismiss-keyguard

tests=(
    com.nuvio.tv.ui.screens.player.PlaybackSourceTimelineIntegrationTest
    com.nuvio.tv.ui.screens.player.DashPreambleIntegrationTest
    com.nuvio.tv.ui.screens.player.StreamSourcesPanelRemoteTest
    com.nuvio.tv.ui.screens.stream.StreamFilterRemoteTest
    com.nuvio.tv.ui.components.ContinueWatchingCoilTest
)
classes=$(IFS=,; printf '%s' "${tests[*]}")
./gradlew --max-workers=2 -Pdebuggable=true -PtclUnsignedRelease=true \
    "-Pandroid.testInstrumentationRunnerArguments.class=$classes" :app:connectedFullDebugAndroidTest
find app/build/outputs/androidTest-results -name 'TEST-*.xml' -exec cp {} "$results" \;
application_id=$(jq -er '.applicationId' app/build/outputs/apk/full/debug/output-metadata.json)
"${adb[@]}" shell run-as "$application_id" test -s files/c11-source-filters.png
"${adb[@]}" exec-out run-as "$application_id" cat files/c11-source-filters.png > "$results/source-filters.png"
python3 - "$results/source-filters.png" <<'PY'
from pathlib import Path
from sys import argv

with Path(argv[1]).open("rb") as capture:
    if capture.read(16) != b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR":
        raise SystemExit("The D-pad fixture did not export a PNG capture")
PY
report 'Android TV fixtures passed on API 36. See test XML and the D-pad filter capture.'
