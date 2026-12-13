#!/usr/bin/env bash
# Source from the temporary Android TV job only.
set -euo pipefail
[[ "$GITHUB_ACTIONS" == true && "$GITHUB_REF" == refs/heads/nuviotv-tv-p755 ]]
root=$PWD
base=b051452f342bd8f58319d97d4915f46f5437fbf8
control="$RUNNER_TEMP/c17-control"
fixture=app/src/androidTest/java/com/nuvio/tv/ui/screens/player/ProductionPlaybackRecoveryTest.kt
assets=app/src/androidTest/assets
package=com.nuvio.tv.ui.screens.player
gradle=(./gradlew --max-workers=2 -Pdebuggable=true -PtclUnsignedRelease=true)
if ! command -v ffmpeg >/dev/null || ! command -v ffprobe >/dev/null; then
    sudo apt-get update -qq
    sudo apt-get install -y --no-install-recommends ffmpeg
fi
bash scripts/c17/gerar-midia.sh
bash scripts/c17/live.sh
python3 scripts/c17/validar.py > "$results/transport.json"
cp scripts/c17/c17-vod.mp4 "$assets/"
sha256sum "$assets"/c17-* > "$results/media.sha256"

control_tree() {
    git fetch --no-tags --depth=1 origin "$base"
    git worktree add --detach "$control" "$base"
    test "$(git -C "$control" rev-parse HEAD)" = "$base"
    cp "$fixture" "$(dirname "$fixture")"/C17*.kt "$(dirname "$fixture")"/C18Openings.kt "$control/$(dirname "$fixture")/"
    cp "$assets"/c17-* "$control/$assets/"
    cp local.dev.properties "$control/"
    (
        cd "$control"
        python3 native/usenet/scripts/fetch_prebuilts.py
        git diff --exit-code -- app/src/main app/build.gradle.kts app/libs gradle
        sha256sum --check "$results/media.sha256"
    )
}

assemble_lab() {
    "${gradle[@]}" :app:assembleFullDebugAndroidTest
    local apk
    apk=$(find app/build/outputs/apk/androidTest -name '*.apk' -print -quit)
    test -n "$apk"
    unzip -p "$apk" assets/c17-vod.mp4 | cmp - "$assets/c17-vod.mp4"
}

run_lab() {
    local out="$results/$1" selected="$2" rc=0 logger
    mkdir -p "$out"
    git rev-parse HEAD > "$out/revision.txt"
    "${adb[@]}" logcat -b main -v brief -T 1 -s C18Lab:I C16Window:I C17Vod:I C17Live:I C15Fixture:I C14Fixture:I A11Fixture:I C12Fixture:I > "$out/observations.txt" &
    logger=$!
    "${gradle[@]}" "-Pandroid.testInstrumentationRunnerArguments.class=$selected" \
        "-Pandroid.testInstrumentationRunnerArguments.listener=$package.C18Installed" \
        "-Pandroid.testInstrumentationRunnerArguments.trial=$1" :app:connectedFullDebugAndroidTest --rerun || rc=$?
    find app/build/outputs/androidTest-results -name 'TEST-*.xml' -exec cp {} "$out" \;
    kill "$logger" 2>/dev/null || true
    wait "$logger" || true
    test -s "$out/observations.txt" || return 1
    local app_apk digest
    for app_apk in app/build/outputs/apk/full/debug/*.apk; do
        digest=$(sha256sum "$app_apk" | cut -d ' ' -f1)
        if grep -F "trial=$1 sha256=$digest " "$out/observations.txt" > "$out/installation.txt"; then
            return "$rc"
        fi
    done
    echo 'No installed base APK matches this checkout' >&2
    return 1
}
vod_methods=$(sed -n 's/^    fun \(c17[A-Za-z0-9]*\)().*/\1/p' "$fixture" | sed "s/^/$package.ProductionPlaybackRecoveryTest#/" | paste -sd ,)
test -n "$vod_methods"
