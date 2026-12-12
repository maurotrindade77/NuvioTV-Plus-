#!/usr/bin/env bash
# Only used by the isolated Android TV CI emulator. No device at the user's home is targeted.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "$GITHUB_REF" == refs/heads/nuviotv-tv-p755 ]]
results="$RUNNER_TEMP/tcl-android-fixtures/window"
mkdir -p "$results"
root=$PWD
base=285569c0cc26d2b1d6ef518667b4e920d3b6156b
control="$RUNNER_TEMP/c15-control"
git fetch --no-tags --depth=1 origin "$base"
git worktree add --detach "$control" "$base"
test "$(git -C "$control" rev-parse HEAD)" = "$base"
fixture=app/src/androidTest/java/com/nuvio/tv/ui/screens/player/ProductionPlaybackRecoveryTest.kt
cp "$fixture" "$control/$fixture"
cp local.dev.properties "$control/"
(
    cd "$control"
    python3 native/usenet/scripts/fetch_prebuilts.py
    git diff --exit-code -- app/src/main app/build.gradle.kts
)
adb=("$ANDROID_HOME/platform-tools/adb" -s emulator-5554)
round=0
failed=0
for edition in C15 C16 C16 C15 C15 C16; do
    round=$((round+1))
    if [[ "$edition" == C15 ]]; then cd "$control"; else cd "$root"; fi
    target="$results/$round-$edition"
    mkdir -p "$target"
    git rev-parse HEAD > "$target/revision.txt"
    "${adb[@]}" logcat -b main -v brief -T 1 -s C16Window:I > "$target/observations.txt" &
    logger=$!
    status=0
    ./gradlew --max-workers=2 -Pdebuggable=true -PtclUnsignedRelease=true \
        "-Pandroid.testInstrumentationRunnerArguments.class=com.nuvio.tv.ui.screens.player.WindowPairTest" \
        "-Pandroid.testInstrumentationRunnerArguments.windowTrial=$round" \
        :app:connectedFullDebugAndroidTest --rerun || status=$?
    find app/build/outputs/androidTest-results -name 'TEST-*.xml' -exec cp {} "$target" \;
    kill "$logger" 2>/dev/null || true
    wait "$logger" || true
    cat "$target/observations.txt"
    if ((status != 0)); then failed=1; fi
    test "$(grep -c 'C16Window.*loss=' "$target/observations.txt")" = 2 || failed=1
    python3 - "$target" <<'PY' || failed=1
import sys, pathlib, xml.etree.ElementTree as ET
tests = [t for p in pathlib.Path(sys.argv[1]).glob("TEST-*.xml") for t in ET.parse(p).findall("testcase")]
assert sorted(t.get('name') for t in tests) == ['delayInsideWindow', 'segmentOutsideWindow']
assert not any(e.tag in ("failure", "error", "skipped") for t in tests for e in t)
PY
done
exit "$failed"
