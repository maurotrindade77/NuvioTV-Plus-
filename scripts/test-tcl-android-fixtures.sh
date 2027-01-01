#!/usr/bin/env bash
set -euo pipefail

# Never downgrade or reuse an installation. Each half gets a fresh TV on
# the same runner. Run the second half even if a measurement fails.
if [[ "$C17_LAB" =~ ^(lag|clock|vodclock)-(AC|CA)$ ]]; then
    test "$TCL_LAB_STAGE" = "${C17_LAB%-*}"
    test "$TCL_ANDROID_FIXTURES_ONLY" = true
    order=${C17_LAB#*-}
    failed=0
    for leg in "${order:0:1}" "${order:1:1}"; do
        C17_LAB="$TCL_LAB_STAGE-$leg" bash "$0" || failed=1
    done
    exit "$failed"
fi

results="${RUNNER_TEMP:?}/tcl-android-fixtures"
if [[ "$C17_LAB" == lag-* || "$C17_LAB" == clock-* || "$C17_LAB" == vodclock-* ]]; then results="$results/pair-$C17_LAB"; fi
mkdir -p "$results"
report() { printf '%s\n' "$*" | tee "$results/status.txt" >> "${GITHUB_STEP_SUMMARY:?}"; }
export ANDROID_USER_HOME="$RUNNER_TEMP/tcl-android-user"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
if [[ "$C17_LAB" == lag-* || "$C17_LAB" == clock-* || "$C17_LAB" == vodclock-* ]]; then
    export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd-$C17_LAB"
fi
mkdir -p "$ANDROID_AVD_HOME"

if [[ ! -e /dev/kvm ]]; then
    report 'Android TV fixtures unavailable: the GitHub runner has no /dev/kvm.'
    exit 1
fi
sudo chmod a+rw /dev/kvm
# Preserve SDK download failures separately. Only retry installation on a fresh runner.
for attempt in 1 2 3; do
    if "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" 'emulator' 'system-images;android-36;android-tv;x86_64' \
        > "$results/sdk.log" 2>&1; then break; fi
    cp "$results/sdk.log" "$results/sdk-attempt-$attempt.log"
    if [[ "$attempt" == 3 ]]; then
        report 'Android TV fixtures unavailable: sdkmanager could not install the Android TV image. See sdk.log.'
        exit 1
    fi
    sleep "$((attempt*10))"
done
if ! "$ANDROID_HOME/emulator/emulator" -accel-check > "$results/acceleration.log" 2>&1; then
    report 'Android TV fixtures unavailable: emulator -accel-check failed. See acceleration.log.'
    exit 1
fi
printf 'no\n' | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd \
    -n c11_test_tv -k 'system-images;android-36;android-tv;x86_64' -d tv_1080p \
    -p "$ANDROID_AVD_HOME/c11_test_tv.avd"
"$ANDROID_HOME/emulator/emulator" -list-avds > "$results/avds.log" 2>&1
if ! grep -Fxq c11_test_tv "$results/avds.log"; then
    report 'Android TV fixtures unavailable: the emulator could not locate the created AVD. See avds.log.'
    exit 1
fi
"$ANDROID_HOME/platform-tools/adb" start-server
"$ANDROID_HOME/emulator/emulator" -avd c11_test_tv -port 5554 \
    -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu swiftshader -memory 2304 -cores 2 \
    > "$results/emulator.log" 2>&1 &
emulator_pid=$!
trap 'kill "$emulator_pid" 2>/dev/null || true; wait "$emulator_pid" 2>/dev/null || true' EXIT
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
    exit 1
fi

for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
    # sys.boot_completed may precede the settings service on an otherwise healthy AVD.
    for attempt in {1..6}; do
        if "${adb[@]}" shell settings put global "$setting" 0; then break; fi
        [[ $attempt -lt 6 ]] || exit 1
        sleep 2
    done
done
# ADB may reconnect once just after boot. Require all three operations to finish.
for attempt in {1..6}; do
    if "${adb[@]}" shell input keyevent KEYCODE_WAKEUP &&
        "${adb[@]}" shell wm dismiss-keyguard &&
        "${adb[@]}" shell getprop ro.product.cpu.abilist > "$results/abis.txt" &&
        grep -q x86_64 "$results/abis.txt"; then break; fi
    [[ $attempt -lt 6 ]] || exit 1
    sleep 3
done

if [[ "$C17_LAB" == historical || "$C17_LAB" == historical21 ]]; then
    reference=602b5535c86d349650cb0c1c6253e39ff72ccf0b
    if [[ "$C17_LAB" == historical21 ]]; then reference=b45d8c4d21190266155b19e99940cd7caaaf7704; fi
    git fetch --no-tags --depth=1 origin "$reference"
    git worktree add --detach "$RUNNER_TEMP/historical" "$reference"
    cp local.dev.properties "$RUNNER_TEMP/historical/"
    cd "$RUNNER_TEMP/historical"
    for attempt in 1 2 3; do
        python3 native/usenet/scripts/fetch_prebuilts.py && break
        if [[ "$attempt" == 3 ]]; then exit 1; fi
        sleep "$((attempt * 5))"
    done
    git diff --exit-code -- app/src/main app/build.gradle.kts gradle
    source scripts/c17/lab.sh
    test "$(git rev-parse HEAD)" = "$reference"
    if [[ "$C17_LAB" == historical21 ]]; then
        # C21 originally ran as HEAD. Here GitHub identifies the C22 orchestrator.
        # Pin the upgrade assertion to C21 without modifying its checkout or CI identity.
        python3 - "$RUNNER_TEMP/upgrade-c21.sh" <<'PYTHON'
import sys
from pathlib import Path
script = Path("scripts/c17/upgrade.sh").read_text()
needle = 'expected=$GITHUB_SHA; code=1106'
if script.count(needle) != 1:
    raise SystemExit("Unrecognized C21 upgrade assertion")
Path(sys.argv[1]).write_text(script.replace(needle, 'expected=$reference; code=1106'))
PYTHON
        source "$RUNNER_TEMP/upgrade-c21.sh"
    else
        source scripts/c17/upgrade.sh
    fi
    exit 0
fi
source scripts/c17/lab.sh
case "$C17_LAB" in
    header-A|film-*|live-*|stuck-*|loss-*|lag-*|clock-*|vodclock-*|repair-*|display-*|joint-*|sport-*|swap-*|local-*|surface-*) source scripts/c17/duration.sh; exit 0 ;;
    range)
        assemble_both
        prefix=range
        round=0
        for edition in A C C A A C; do
            select_mode "$edition"
            round=$((round+1))
            run_lab "$prefix-$round-$edition" "$package.C21RangeTest"
        done
        # Separate installations after all historical measurements, with metering on for both.
        for edition in A C; do
            select_mode "$edition"
            run_lab "seek-c44-$edition" "$package.C44VodSeekAndroidTest#directRangeAndResume,$package.C44VodSeekAndroidTest#transient502AndResume"
        done
        exit 0 ;;
    selector|selector-A)
        suffix=""
        if [[ "$C17_LAB" == selector-A ]]; then
            control_tree
            cd "$control"
            python3 "$root/scripts/c17/reference-selector.py"
            git diff --exit-code -- app/src/main app/build.gradle.kts gradle
            git diff -- 'app/src/androidTest/*/C21Remote.kt' > "$results/reference.diff"
            test -s "$results/reference.diff"
            suffix=-A
        fi
        assemble_lab
        selection="$package.StreamSourcesPanelRemoteTest#c21Remote,$package.EpisodeSourcesRemoteTest#c21Remote,com.nuvio.tv.ui.screens.stream.StreamFilterRemoteTest#c21Remote"
        if [[ "$C17_LAB" == selector && "$TCL_LAB_STAGE" != baseline ]]; then
            selection+=",com.nuvio.tv.ui.screens.stream.C23SourceCardTest"
        fi
        failed=0
        for size in 1080 720; do
            if [[ "$size" == 720 ]]; then
                "${adb[@]}" shell wm size 1280x720
                "${adb[@]}" shell wm density 213
            fi
            for layout in standard large standard-rtl large-rtl; do
                scale=1.0
                if [[ "$layout" == large* ]]; then scale=1.25; fi
                "${adb[@]}" shell settings put system font_scale "$scale"
                trial="panel-selector-$size-$layout$suffix"
                "${adb[@]}" shell rm -f '/data/local/tmp/c21-*.png'
                run_lab "$trial" "$selection" || failed=1
                for panel in INITIAL CURRENT EPISODE; do
                    for state in top menu filtered zero expanded all distant; do
                        file="c21-$panel-$state.png"
                        "${adb[@]}" pull "/data/local/tmp/$file" "$results/$trial/$file" || failed=1
                    done
                done
                python3 - "$results/$trial" "$size" <<'PYCAP' || failed=1
import struct, sys, pathlib
images = list(pathlib.Path(sys.argv[1]).glob('c21-*.png'))
assert len(images) == 21
for image in images:
    raw = image.read_bytes()
    assert len(raw)>2000 and raw[:8]==b'\x89PNG\r\n\x1a\n'
    assert struct.unpack_from('>II',raw,16)==(int(sys.argv[2])*16//9,int(sys.argv[2]))
PYCAP
            done
        done
        exit "$failed" ;;
    patience)
        assemble_both
        failed=0
        for edition in A C D B; do
            select_mode "$edition"
            run_lab "patience-$edition" "$package.ProductionPlaybackRecoveryTest#c24WaitForSlowBody" || failed=1
        done
        exit "$failed" ;;
    segment)
        assemble_both
        failed=0
        index=0
        for edition in A C D B C A B D B D C A D B A C; do
            select_mode "$edition"
            index=$((index+1))
            run_lab "fixed-$index-$edition" "$package.ProductionPlaybackRecoveryTest#c24SameSegment" || failed=1
        done
        exit "$failed" ;;
    dns-grid)
        assemble_both
        failed=0
        for edition in A C D B; do
            select_mode "$edition"
            cases=(system-stock cloud-stock cloud-custom system-custom)
            if [[ "$edition" == C || "$edition" == B ]]; then
                cases=(system-custom cloud-custom cloud-stock system-stock)
            fi
            for condition in "${cases[@]}"; do
                run_lab "dns-$condition-$edition" "$package.C18Openings#pairedColdWarmAndGrid" || failed=1
            done
        done
        exit "$failed" ;;
    calibration|supervision)
        selected="$package.ProductionPlaybackRecoveryTest#c24PartialBody,$package.ProductionPlaybackRecoveryTest#c24ResidualHold,$package.ProductionPlaybackRecoveryTest#c24TransientSegment404"
        failed=0
        if [[ "$C17_LAB" == calibration ]]; then
            assemble_lab
            for edition in C D; do run_lab "control-$edition" "$selected" || failed=1; done
        else
            assemble_both
            for edition in A C D B; do
                select_mode "$edition"
                run_lab "supervision-$edition" "$selected" || failed=1
            done
        fi
        exit "$failed" ;;
    navigation)
        assemble_both
        failed=0
        for edition in A C D B; do
            select_mode "$edition"
            run_lab "navigation-$edition" "$package.ProductionPlaybackRecoveryTest#c21NavigateWhilePlaying,$package.ProductionPlaybackRecoveryTest#episodeFiltersKeepTheOriginalPlaybackUntilSourceConfirmation" || failed=1
        done
        exit "$failed" ;;
    pairs|vod|vod2|vod3) source scripts/test-tcl-window-pairs.sh; exit 0 ;;
    upgrade-*) source scripts/c17/upgrade.sh; exit 0 ;;
    block-*)
        assemble_both
        order=${C17_LAB#*-}
        both="$order$(rev <<< "$order")"
        for ((i=0; i<8; i++)); do
            edition=${both:i:1}
            select_mode "$edition"
            run_lab "block/$order-$((i+1))-$edition" "$package.C20PairedTest#healthyBlock"
        done
        report "$C17_LAB passed on API 36."
        exit 0 ;;
    openings-[1-6])
        # Keep all 24 trials in their original counterbalanced blocks. Each runner
        # compares both versions and both meter states on the same emulator.
        orders=(ABCD BDAC CADB DCBA ACBD DBCA)
        index=$(( ${C17_LAB#openings-} - 1 ))
        order=${orders[index]}
        trial=$((index*4))
        assemble_both
        for ((i=0; i<4; i++)); do
            edition=${order:i:1}
            trial=$((trial+1))
            select_mode "$edition"
            run_lab "open/$trial-$edition" "$package.C18Openings"
            test "$(grep -c 'C18Lab.*condition=' "$results/open/$trial-$edition/observations.txt")" -eq 54
        done
        report "$C17_LAB passed on API 36."
        exit 0 ;;
    hour-*|stress-*)
        edition=${C17_LAB#*-}
        if [[ "$edition" == A || "$edition" == B ]]; then control_tree; cd "$control"; fi
        assemble_lab
        if [[ "$C17_LAB" == hour-* ]]; then
            run_lab "$C17_LAB" "$package.C17HourTest"
            duration=$(sed -n 's/.*end elapsed=\([0-9]*\) hits=0 interruptedMs=0.*/\1/p' "$results/$C17_LAB/observations.txt")
            test "$duration" -ge 3660000
        else
            run_lab "$C17_LAB" "$package.C17StressTest"
            test "$(grep -c 'end elapsed=' "$results/$C17_LAB/observations.txt")" -eq 12
        fi
        report "$C17_LAB passed on API 36."
        exit 0 ;;
    main) assemble_lab ;;
    *) exit 1 ;;
esac

if [[ "$TCL_LAB_STAGE" == log ]]; then
    selection="$package.C22LocalToolsTest,$package.C28PlaybackLogTest,com.nuvio.tv.ui.screens.settings.C28LogReaderTest"
    selection+=",$package.ProductionPlaybackRecoveryTest#c24SameSegment"
    run_lab log1080 "$selection"
    for size in 1080 720; do
        if [[ "$size" == 720 ]]; then
            "${adb[@]}" shell wm size 1280x720
            "${adb[@]}" shell wm density 213
            run_lab log720 "com.nuvio.tv.ui.screens.settings.C28LogReaderTest"
        fi
        for page in summary marks; do
            "${adb[@]}" pull "/data/local/tmp/c28-$page.png" "$results/c28-$size-$page.png"
            "${adb[@]}" shell rm "/data/local/tmp/c28-$page.png"
        done
    done
    report "Playback log in Android TV with controlled HLS delay and two display sizes."
    exit 0
fi

tests=(
    com.nuvio.tv.ui.screens.player.C44VodSeekAndroidTest
    com.nuvio.tv.ui.screens.player.C32RemoteTest
    com.nuvio.tv.ui.screens.player.SourceNavigationDuringSearchTest
    com.nuvio.tv.ui.screens.player.C32PlaybackRouteTest
    com.nuvio.tv.ui.screens.stream.C23SourceCardTest
    com.nuvio.tv.ui.screens.player.C22LocalToolsTest
    com.nuvio.tv.ui.screens.settings.C28LogReaderTest
    com.nuvio.tv.ui.screens.player.C28PlaybackLogTest
    com.nuvio.tv.ui.screens.player.C20PlaybackUsageAndroidTest
    com.nuvio.tv.ui.screens.player.C20SecureMediaTest
    com.nuvio.tv.ui.screens.player.C19PlaybackUsageAndroidTest
    com.nuvio.tv.ui.screens.player.PlaybackSourceTimelineIntegrationTest
    com.nuvio.tv.ui.screens.player.ProductionPlaybackRecoveryTest
    com.nuvio.tv.ui.screens.player.DashPreambleIntegrationTest
    com.nuvio.tv.ui.screens.player.LiveTvRemoteTest
    com.nuvio.tv.ui.screens.player.C50AssAndroidTest
    com.nuvio.tv.ui.screens.library.C51FocusAndroidTest
    com.nuvio.tv.ui.screens.downloads.C52OfflineAndroidTest
    com.nuvio.tv.ui.screens.downloads.C54MediaAndroidTest
    com.nuvio.tv.ui.screens.player.StreamSourcesPanelRemoteTest
    com.nuvio.tv.ui.screens.player.EpisodeSourcesRemoteTest
    com.nuvio.tv.ui.screens.stream.StreamFilterRemoteTest
    com.nuvio.tv.ui.components.ContinueWatchingCoilTest
    com.nuvio.tv.ui.screens.detail.EpisodeRatingsSurfacesTest
    com.nuvio.tv.ui.screens.settings.DnsDiagnosticLayoutTest
    com.nuvio.tv.ui.screens.settings.PlaybackSettingsOrganizationTest#c17ReadLongTraceToLastPageAndBack
    com.nuvio.tv.ui.screens.settings.PlaybackSettingsOrganizationTest#attemptHistoryOpensOnCloseAndNavigatesWithDpad
)
classes=$(IFS=,; printf '%s' "${tests[*]}")
test_status=0
run_lab suite "$classes" || test_status=$?
cp "$results/suite/observations.txt" "$results/playback-counters.txt"
capture_status=0
for screen in initial current episode; do
    "${adb[@]}" pull "/data/local/tmp/c12-sources-$screen.png" "$results/sources-$screen.png" || capture_status=1
done
for screen in favorites recent live attempt menu collapsed dns-live dns-attempt; do
    "${adb[@]}" pull "/data/local/tmp/c15-$screen.png" "$results/c15-$screen.png" || capture_status=1
done
python3 - "$results" <<'PY' || capture_status=1
from pathlib import Path
from struct import unpack_from
from sys import argv
import zlib

for path in sorted(Path(argv[1]).glob("*.png")):
    capture = path.read_bytes()
    assert capture[:8] == b"\x89PNG\r\n\x1a\n", "Invalid PNG signature"
    # UiAutomation takes an opaque RGB screenshot. The Compose sources captures use RGBA.
    width, height, depth, color, compression, filtering, interlace = unpack_from(">2I5B", capture, 16)
    assert (width, height, depth, compression, filtering, interlace) == (1920, 1080, 8, 0, 0, 0)
    assert color in ((2, 6) if path.name.startswith("c15-") else (6,)), "Unexpected Android TV capture format"
    channels = {2: 3, 6: 4}[color]
    offset = 8
    pixels = bytearray()
    while offset < len(capture):
        size, kind = unpack_from(">I4s", capture, offset)
        offset += 8
        data = capture[offset:offset + size]
        offset += size
        assert unpack_from(">I", capture, offset)[0] == zlib.crc32(kind + data), "Invalid PNG chunk"
        offset += 4
        if kind == b"IDAT":
            pixels.extend(data)
        if kind == b"IEND":
            break
    assert kind == b"IEND" and offset == len(capture), "Incomplete PNG"
    assert len(zlib.decompress(pixels)) == height * (width * channels + 1), "Invalid PNG image data"
PY
for size in 1080 720; do
    "${adb[@]}" shell settings put system font_scale 1.0
    if [[ "$size" == 720 ]]; then
        "${adb[@]}" shell wm size 1280x720
        "${adb[@]}" shell wm density 213
        run_lab panel720 "com.nuvio.tv.ui.screens.settings.C19UsagePanelTest" || test_status=1
    else
        run_lab panel1080 "com.nuvio.tv.ui.screens.settings.C19UsagePanelTest,com.nuvio.tv.ui.screens.settings.C20UsagePanelTest" || test_status=1
    fi
    for screen in summary history detail months; do
        "${adb[@]}" pull "/data/local/tmp/c19-$screen.png" "$results/c20-$size-$screen.png" || capture_status=1
    done
    "${adb[@]}" shell settings put system font_scale 1.25
    run_lab "panel-large-$size" "com.nuvio.tv.ui.screens.settings.C19UsagePanelTest" || test_status=1
    for screen in summary history detail months; do
        "${adb[@]}" pull "/data/local/tmp/c19-$screen.png" "$results/c20-$size-large-$screen.png" || capture_status=1
    done
done
"${adb[@]}" shell settings put system font_scale 1.0
"${adb[@]}" shell wm size reset
"${adb[@]}" shell wm density reset
for screen in intro countdown target end INITIAL CURRENT EPISODE; do
    "${adb[@]}" pull "/data/local/tmp/c32-$screen.png" "$results/c32-$screen.png" || capture_status=1
done
run_lab toggle-C "$package.C20PairedTest#toggleWhilePlaying" || test_status=1
if (( test_status != 0 )); then exit "$test_status"; fi
if (( capture_status != 0 )); then exit "$capture_status"; fi
report 'Android TV fixtures passed on API 36. See the test XML and screen captures.'
