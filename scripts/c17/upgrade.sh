#!/usr/bin/env bash
# Called only on a fresh Android TV AVD by test-tcl-android-fixtures.sh.
set -euo pipefail
assemble_both
app_id=com.nuviodebug.com
aapt=$(find "$ANDROID_HOME/build-tools" -name aapt2 | sort -V | tail -1)
for tree in "$control" "$root"; do
    cd "$tree"
    "${gradle[@]}" :app:assembleFullDebug :app:assembleFullDebugAndroidTest
done

verify_device() {
    local remote expected
    remote=$("${adb[@]}" shell pm path "$1" | tr -d '\r' | sed -n 's/^package://p')
    expected=$(sha256sum "$2" | cut -d' ' -f1)
    test "$("${adb[@]}" shell sha256sum "$remote" | cut -d' ' -f1)" = "$expected"
    echo "$1 $expected" >> "$out/installation.txt"
}

for enabled in true false; do
    for phase in seed update reopen; do
        out="$results/upgrade/$enabled-$phase"
        mkdir -p "$out"
        if [[ "$phase" == seed ]]; then cd "$control"; else cd "$root"; fi
        git rev-parse HEAD > "$out/revision.txt"
        if [[ "$phase" == seed ]]; then expected=$base; code=$control_code; else expected=$GITHUB_SHA; code=$candidate_code; fi
        test "$(cat "$out/revision.txt")" = "$expected"
        app=$(find app/build/outputs/apk/full/debug -name '*x86_64*.apk' -print -quit)
        test_apk=$(find app/build/outputs/apk/androidTest -name '*.apk' -print -quit)
        test_id=$("$aapt" dump badging "$test_apk" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
        test -n "$test_id"
        if [[ "$phase" == seed && "$enabled" == false ]]; then
            "${adb[@]}" uninstall "$test_id"
            "${adb[@]}" uninstall "$app_id"
        fi
        "${adb[@]}" shell am force-stop "$app_id"
        if [[ "$phase" != reopen ]]; then
            "${adb[@]}" install -t -r "$app"
            "${adb[@]}" install -t -r "$test_apk"
        fi
        verify_device "$app_id" "$app"
        verify_device "$test_id" "$test_apk"
        "${adb[@]}" logcat -c
        "${adb[@]}" shell am instrument -w -r -e class "$package.C20UpgradeFixture" \
            -e phase "$phase" -e state "$enabled" "$test_id/androidx.test.runner.AndroidJUnitRunner" \
            | tee "$out/instrument.txt"
        "${adb[@]}" logcat -d -v brief -s C18Lab:I > "$out/observations.txt"
        grep -F 'OK (1 test)' "$out/instrument.txt"
        grep -F "upgrade=$phase schema=2 code=$code persisted=$enabled actual=$enabled count=10 bytes=11000" "$out/observations.txt"
    done
done
report 'Both installations preserved schema, settings and usage on upgrade and reopen.'
