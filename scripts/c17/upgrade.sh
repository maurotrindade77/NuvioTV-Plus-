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

# One fresh AVD for each mode and state, never uninstall or clear data.
IFS=- read -r kind mode enabled <<< "$C17_LAB"
[[ $kind == upgrade && $mode =~ ^(BLOCK|ASK|ALLOW)$ && $enabled =~ ^(true|false)$ ]]
for phase in seed update reopen restart; do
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
    if [[ "$phase" == restart ]]; then
        boot_id=$("${adb[@]}" shell cat /proc/sys/kernel/random/boot_id)
        "${adb[@]}" reboot
        timeout 150 "${adb[@]}" wait-for-device
        for attempt in {1..90}; do
            [[ $("${adb[@]}" shell getprop sys.boot_completed | tr -d '\r') == 1 ]] && break
            sleep 2
        done
        [[ $("${adb[@]}" shell getprop sys.boot_completed | tr -d '\r') == 1 ]]
        test "$boot_id" != "$("${adb[@]}" shell cat /proc/sys/kernel/random/boot_id)"
        "${adb[@]}" shell input keyevent KEYCODE_WAKEUP
        "${adb[@]}" shell wm dismiss-keyguard
        python3 "$root/scripts/c17/restart.py" ready "$out" "$boot_id" "$test_id" "${adb[@]}"
        new_boot=$("${adb[@]}" shell cat /proc/sys/kernel/random/boot_id)
        test "$new_boot" != "$boot_id"
        "${adb[@]}" shell log -t C38Boot STOP
    fi
    "${adb[@]}" shell am force-stop "$app_id"
    if [[ "$phase" == seed || "$phase" == update ]]; then
        "${adb[@]}" install -t -r "$app"
        "${adb[@]}" install -t -r "$test_apk"
    fi
    verify_device "$app_id" "$app"
    verify_device "$test_id" "$test_apk"
    listener=()
    if [[ "$phase" == restart ]]; then
        listener=(-e listener "$package.C38UpgradeListener")
        "${adb[@]}" shell log -t C38Boot START
    else
        "${adb[@]}" logcat -c
    fi
    # Preserve the original exit status, even when ADB itself goes away.
    status=0
    timeout 120 "${adb[@]}" shell am instrument -w -r -e class "$package.C20UpgradeFixture" "${listener[@]}" \
        -e http "$mode" -e phase "$phase" -e state "$enabled" "$test_id/androidx.test.runner.AndroidJUnitRunner" \
        | tee "$out/instrument.txt" || status=$?
    if [[ "$phase" == restart ]]; then
        timeout 8 "${adb[@]}" shell log -t C38Boot END || status=$?
        if ! grep -qF 'OK (1 test)' "$out/instrument.txt"; then sleep 2; fi
        python3 "$root/scripts/c17/restart.py" collect "$out" "$new_boot" "$status" "${adb[@]}" || status=1
    fi
    timeout 10 "${adb[@]}" logcat -d -v brief -s C18Lab:I > "$out/observations.txt" || status=1
    if [[ "$status" != 0 ]] || ! grep -F 'OK (1 test)' "$out/instrument.txt"; then
        # On a disposable TV, preserve exception classes and stack frames only.
        # An instrumentation process can die before it emits a C18Lab line.
        timeout 10 "${adb[@]}" logcat -b crash -d -v raw -s AndroidRuntime:E |
            sed -nE '/^[[:space:]]*at [a-zA-Z0-9_.]+/p; s/^((Caused by: )?[[:alnum:]_.$]+(Exception|Error)).*/\1/p' \
            > "$out/crash-frames.txt" || true
        exit 1
    fi
    grep -F "upgrade=$phase schema=2 code=$code persisted=$enabled actual=$enabled count=10 bytes=11000" "$out/observations.txt"
    grep -F "http=$mode isolated=3 dns=$enabled permissions=ok buffer=3 controls=3 journal=3" "$out/observations.txt"
done
report "Preserved $mode state=$enabled on update, reopen and reboot."
