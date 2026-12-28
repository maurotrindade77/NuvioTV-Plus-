#!/usr/bin/env bash
# Run one installation per runner. Gradle UTP has a shorter timeout than the feature film.
set -euo pipefail
# Counterbalance build order on one disposable AVD. Reinstall both debug
# packages for each leg so neither app data nor a downgrade affects the pair.
if [[ "$TCL_LAB_STAGE" == c34audit ]]; then
    [[ "$C17_LAB" == repair-A-audit || "$C17_LAB" == repair-C-audit ]]
    TCL_LAB_STAGE=repair
fi
if [[ "$TCL_LAB_STAGE" == paired || "$TCL_LAB_STAGE" == repair ]]; then
    [[ "$TCL_ANDROID_FIXTURES_ONLY" == true && "$GITHUB_ACTIONS" == true && "${adb[2]}" == emulator-5554 ]]
    # No injected playback commands. Prevent the TV fixture from sleeping during long runs.
    # After boot, adb can reconnect even after the ABI check. Retry just
    # these idempotent setup commands, never a timed trial or a playback error.
    for wake_try in {1..6}; do
        if "${adb[@]}" shell svc power stayon true &&
           "${adb[@]}" shell settings put system screen_off_timeout 7200000; then
            break
        fi
        [[ $wake_try -lt 6 ]] || exit 1
        echo "TV display setup incomplete ($wake_try/6), retrying before measurement" >&2
        sleep 3
    done
    if [[ "$C17_LAB" == repair-A ]]; then TCL_LAB_STAGE=repair; fi
fi
if [[ "$C17_LAB" == repair-ACCA || "$C17_LAB" == repair-CAAC ]]; then
    [[ ( "$TCL_LAB_STAGE" == paired || "$TCL_LAB_STAGE" == repair ) && "$TCL_ANDROID_FIXTURES_ONLY" == true &&
       "$GITHUB_ACTIONS" == true && "${adb[2]}" == emulator-5554 ]]
    order=${C17_LAB#*-}
    # Match the migration suite. Finish both builds before the first observation
    # and reuse their exact debug APKs on the same fresh TV runner.
    assemble_both
    for tree in "$control" "$root"; do
        cd "$tree"
        "${gradle[@]}" :app:assembleFullDebug :app:assembleFullDebugAndroidTest
    done
    cd "$root"
    TCL_LAB_STAGE=repair
    for leg in 0 1 2 3; do
        (
            C17_LAB="repair-${order:leg:1}-p$leg"
            source scripts/c17/duration.sh
            [[ "$test_id" == com.nuviodebug.com.test ]]
            "${adb[@]}" uninstall "$test_id"
            "${adb[@]}" uninstall com.nuviodebug.com
        )
    done
    return
fi
edition=${C17_LAB#*-}
edition=${edition%%-*}
if [[ "$TCL_LAB_STAGE" == c27verify && ( "$edition" == H || "$edition" == J ) ]]; then edition=A; fi
if [[ "$edition" == A ]]; then
    if [[ "$C17_LAB" != repair-A-p? ]]; then control_tree; fi
    cd "$control"
    expected=$base
    code=$control_code
else
    expected=$GITHUB_SHA
    code=$candidate_code
fi
if [[ "$C17_LAB" == surface-X || "$C17_LAB" == joint-Y || "$C17_LAB" == joint-Z ]]; then
    # Disposable x86_64 FullDebug checkout. The candidate source tree and release remain unchanged.
    [[ "$TCL_LAB_STAGE" == surface || "$TCL_LAB_STAGE" == joint ]]
    test "$TCL_ANDROID_FIXTURES_ONLY" = true
    python3 scripts/c17/surface-experiment.py
    git diff -- app/src/main > "$results/experiment.diff"
    sha256sum "$results/experiment.diff"
fi
if [[ "$TCL_LAB_STAGE" == c27gate && ( "$C17_LAB" == repair-R || "$C17_LAB" == repair-T ) ]]; then
    python3 scripts/c17/c27-start-study.py
    git diff -- app/src/main > "$results/start.diff"
    test -s "$results/start.diff"
fi
if [[ ( "$TCL_LAB_STAGE" == c27cover && "$C17_LAB" == repair-W ) || ( "$TCL_LAB_STAGE" == c27gate && "$C17_LAB" == repair-T ) ]]; then
    python3 scripts/c17/c27-overlay-study.py
    git diff -- app/src/main > "$results/cover.diff"
    test -s "$results/cover.diff"
fi
if [[ "$TCL_LAB_STAGE" == c28late && "$C17_LAB" == repair-S ]]; then
    # Only the disposable Android TV FullDebug runner sees the one-variable experiment.
    [[ "$TCL_ANDROID_FIXTURES_ONLY" == true && "$GITHUB_ACTIONS" == true ]]
    patch -d app/src/main/java/com/nuvio/tv/ui/screens/player -p0 --fuzz=0 < docs/optimization/tcl-p755/C28/lab/espera.diff
    git diff -- app/src/main > "$results/espera.diff"
    test -s "$results/espera.diff"
fi
if [[ "$TCL_LAB_STAGE" == c28routes && "$C17_LAB" == repair-Y ]]; then
    [[ "$TCL_ANDROID_FIXTURES_ONLY" == true && "$GITHUB_ACTIONS" == true ]]
    patch -d app/src/main/java/com/nuvio/tv/ui/screens/player -p0 --fuzz=0 < docs/optimization/tcl-p755/C28/lab/restrita.diff
    git diff -- app/src/main > "$results/restrita.diff"
    test -s "$results/restrita.diff"
fi
if [[ "$TCL_LAB_STAGE" == overlap ]]; then
    python3 scripts/c17/overlap-trace.py
    git diff -- app/src/main app/src/androidTest/java > "$results/overlap.diff"
fi
if [[ "$C17_LAB" != repair-?-p? ]]; then
    assemble_lab
    "${gradle[@]}" :app:assembleFullDebug :app:assembleFullDebugAndroidTest
fi
out="$results/$C17_LAB"
mkdir -p "$out"
git rev-parse HEAD > "$out/revision.txt"
test "$(cat "$out/revision.txt")" = "$expected"
aapt=$(find "$ANDROID_HOME/build-tools" -name aapt2 | sort -V | tail -1)
app=$(find app/build/outputs/apk/full/debug -name '*x86_64*.apk' -print -quit)
tests=$(find app/build/outputs/apk/androidTest -name '*.apk' -print -quit)
test_id=$("$aapt" dump badging "$tests" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
test -n "$test_id"
"${adb[@]}" install -t -r "$app"
"${adb[@]}" install -t -r "$tests"
check_header() {
    [[ "${adb[2]}" == emulator-5554 && "$GITHUB_ACTIONS" == true && "$TCL_ANDROID_FIXTURES_ONLY" == true ]]
    for size in 1080 720; do
        if [[ "$size" == 720 ]]; then
            "${adb[@]}" shell wm size 1280x720
            "${adb[@]}" shell wm density 213
        fi
        for scale in 1.0 1.25; do
            "${adb[@]}" shell settings put system font_scale "$scale"
            "${adb[@]}" shell rm -f /data/local/tmp/c32-search.png /data/local/tmp/c32-ready.png
            trial="header-$size-$scale-$edition"
            sleep 2
            "${adb[@]}" shell am instrument -w -r -e class "$package.C32HeaderTest" -e trial "$trial" \
                "$test_id/androidx.test.runner.AndroidJUnitRunner" | tee "$out/$trial.txt"
            grep -F 'OK (1 test)' "$out/$trial.txt"
            for state in ready search; do
                "${adb[@]}" pull "/data/local/tmp/c32-$state.png" "$out/$trial-$state.png"
            done
        done
    done
    "${adb[@]}" shell settings put system font_scale 1.0
    "${adb[@]}" shell wm size reset
    "${adb[@]}" shell wm density reset
    if [[ "$edition" == C ]]; then
        for scale in 0 0.5 1; do
            "${adb[@]}" shell settings put global animator_duration_scale "$scale"
            # On the disposable TV the font, size and density resets are asynchronous.
            # Drain pending broadcasts before opening the next instrumentation window.
            local timer="$out/timer-$scale" boot_id status=0
            mkdir -p "$timer"
            python3 "$root/scripts/c17/restart.py" idle "$timer" "${adb[@]}"
            boot_id=$("${adb[@]}" shell cat /proc/sys/kernel/random/boot_id)
            "${adb[@]}" logcat -b main -b events -b system -b crash -c
            "${adb[@]}" shell log -t C38Boot START
            timeout 120 "${adb[@]}" shell am instrument -w -r -e class "$package.C32SkipTimerTest" \
                -e listener "$package.C38UpgradeListener" "$test_id/androidx.test.runner.AndroidJUnitRunner" \
                | tee "$out/timer-$scale.txt" "$timer/instrument.txt" || status=$?
            timeout 8 "${adb[@]}" shell log -t C38Boot END || status=$?
            if ! grep -qF 'OK (1 test)' "$timer/instrument.txt"; then sleep 2; fi
            python3 "$root/scripts/c17/restart.py" collect "$timer" "$boot_id" "$status" "${adb[@]}"
            grep -F 'OK (1 test)' "$out/timer-$scale.txt"
        done
    fi
}

# A stand-alone control can repeat the UI assertions without replaying the long media trial.
if [[ "$C17_LAB" == header-A ]]; then
    [[ "$TCL_LAB_STAGE" == header && "$PWD" == "$control" ]]
    "${adb[@]}" shell dumpsys package com.nuviodebug.com | grep -F "versionCode=$control_code " > "$out/installation.txt"
    check_header
    report "Control header verified at code $control_code."
    return
fi

cd "$RUNNER_TEMP/timeline"
sha256sum --quiet -c timeline.sha256
cp timeline.sha256 audio-markers.csv probe.json "$out/"
"${adb[@]}" shell df -h /data
"${adb[@]}" shell run-as com.nuviodebug.com mkdir -p files/timeline
tar cf - *.ts timeline.m3u8 audio-markers.csv timeline.sha256 | "${adb[@]}" shell -T run-as com.nuviodebug.com tar xf - -C files/timeline
"${adb[@]}" shell 'run-as com.nuviodebug.com sh -c "cd files/timeline && sha256sum -c timeline.sha256"' > "$out/media-check.txt"
test "$(grep -c ': OK' "$out/media-check.txt")" = "$(wc -l < timeline.sha256)"
select_mode "$edition"
digest=$(sha256sum "$app" | cut -d' ' -f1)
testsha=$(sha256sum "$tests" | cut -d' ' -f1)
for trial in check full; do
    [[ "$trial" != full || "$TCL_LAB_STAGE" == integrated || "$TCL_LAB_STAGE" == sport || "$TCL_LAB_STAGE" == lag || "$TCL_LAB_STAGE" == clock || "$TCL_LAB_STAGE" == vodclock || "$TCL_LAB_STAGE" == joint || "$TCL_LAB_STAGE" == display || "$TCL_LAB_STAGE" == repair || "$TCL_LAB_STAGE" == continuity || "$TCL_LAB_STAGE" == overlap || "$TCL_LAB_STAGE" == c27study || "$TCL_LAB_STAGE" == c27cover || "$TCL_LAB_STAGE" == c27gate || "$TCL_LAB_STAGE" == c27verify || "$TCL_LAB_STAGE" == c28study || "$TCL_LAB_STAGE" == c28late || "$TCL_LAB_STAGE" == c28routes ]] || break
    mkdir -p "$out/$trial"
    obs="$out/$trial/observations.txt"
    "${adb[@]}" shell am force-stop com.nuviodebug.com
    "${adb[@]}" logcat -c
    "${adb[@]}" logcat -b main -v brief -s C18Lab:I C21Clock:I > "$obs" &
    logger=$!
    method=continuous
    if [[ "$TCL_LAB_STAGE" == surface ]]; then method=surfaceBinding; fi
    if [[ "$TCL_LAB_STAGE" == sport || "$TCL_LAB_STAGE" == joint ]]; then method=sportCases; fi
    if [[ "$C17_LAB" == stuck-* || "$C17_LAB" == loss-* || "$C17_LAB" == lag-* ]]; then method=stagnation; fi
    fixture_class=C21DurationTest
    if [[ "$TCL_LAB_STAGE" == repair || "$TCL_LAB_STAGE" == continuity || "$TCL_LAB_STAGE" == overlap || "$TCL_LAB_STAGE" == c27study || "$TCL_LAB_STAGE" == c27cover || "$TCL_LAB_STAGE" == c27gate || "$TCL_LAB_STAGE" == c27verify || "$TCL_LAB_STAGE" == c28study || "$TCL_LAB_STAGE" == c28late || "$TCL_LAB_STAGE" == c28routes ]]; then fixture_class=C24DisplayTest; method=sportCases; fi
    if [[ "$TCL_LAB_STAGE" == display ]]; then
        fixture_class=C24DisplayTest
        if [[ "$trial" == check ]]; then method=surfaceBinding; else method=sportCases; fi
    fi
    extra=()
    if [[ "$TCL_LAB_STAGE" == smoke && "$C17_LAB" == stuck-* && "$trial" == check ]]; then
        extra=(-e staleBoundary true)
    fi
    timeout 11000 "${adb[@]}" shell am instrument -w -r -e class "$package.$fixture_class#$method" \
      "${extra[@]}" -e meterState true -e listener "$package.C18Installed" -e trial "$C17_LAB-$trial" \
      "$test_id/androidx.test.runner.AndroidJUnitRunner" | tee "$out/$trial/instrument.txt"
    sleep 1
    kill "$logger" 2>/dev/null || true
    wait "$logger" || true
    grep -F 'OK (1 test)' "$out/$trial/instrument.txt"
    grep -F "trial=$C17_LAB-$trial sha256=$digest code=$code testSha=$testsha " "$obs" > "$out/$trial/installation.txt"
    grep -F "trial=$C17_LAB-$trial enabled=true persisted=true at=" "$obs" >> "$out/$trial/installation.txt"
    grep -F "passed=$C17_LAB-$trial " "$obs"
done
report "$C17_LAB verified at code $code."

# The timed leg has ended, so screenshots cannot affect its playback measurements.
if [[ "$C17_LAB" == repair-A-long || "$C17_LAB" == repair-C-long ]]; then
    check_header
fi

# Run separately, after the timed measurements, with the verified fixture files.
if [[ "$C17_LAB" == repair-C-audit ]]; then
    timeout 120 "${adb[@]}" shell am instrument -w -r -e class "$package.C41ReturnAndroidTest" \
        "$test_id/androidx.test.runner.AndroidJUnitRunner" | tee "$out/c41-return.txt"
    grep -F 'OK (1 test)' "$out/c41-return.txt"
    timeout 120 "${adb[@]}" shell am instrument -w -r -e class "$package.C43ReturnAndroidTest" \
        "$test_id/androidx.test.runner.AndroidJUnitRunner" | tee "$out/c43-return.txt"
    grep -F 'OK (1 test)' "$out/c43-return.txt"
fi
