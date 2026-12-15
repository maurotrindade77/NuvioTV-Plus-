#!/usr/bin/env bash
# Source from the temporary Android TV job only.
set -euo pipefail
[[ "$GITHUB_ACTIONS" == true && "$GITHUB_REF" == refs/heads/nuviotv-tv-p755 ]]
root=$PWD
base=66be904d2888d582d42b81f40e8882ac7f6b1dd8
control="$RUNNER_TEMP/c18-control"
fixture=app/src/androidTest/java/com/nuvio/tv/ui/screens/player/ProductionPlaybackRecoveryTest.kt
assets=app/src/androidTest/assets
package=com.nuvio.tv.ui.screens.player
gradle=(./gradlew --max-workers=2 -Pdebuggable=true -PtclUnsignedRelease=true)
media="$RUNNER_TEMP/synthetic-media"
(cd "$media" && sha256sum --check checksums.txt)
cp "$media"/c17-* "$assets/"
cp "$media/transport.json" "$results/"
sha256sum "$assets"/c17-* > "$results/media.sha256"

control_tree() {
    git fetch --no-tags --depth=1 origin "$base"
    git worktree add --detach "$control" "$base"
    test "$(git -C "$control" rev-parse HEAD)" = "$base"
    # Use the original C18 instrumentation with the same media assets.
    cp "$assets"/c17-* "$control/$assets/"
    cp local.dev.properties "$control/"
    # Use the same first-audio observer in both instrumentations. Keep C18 production intact.
    if [[ "$C17_LAB" == openings ]]; then
        local sources="${fixture%/*}"
        cp "$sources/OpeningAudioClock.kt" "$control/$sources/"
        sed -i '/var playing=-1L/i\                val audioClock = OpeningAudioClock()
            /p.setVideoSurfaceView(surface)/i\                    audioClock.start = start\n                    p.addAnalyticsListener(audioClock)
            s/ready=$ready playing=$playing/ready=$ready playing=$playing firstAudioMs=${audioClock.firstMs}/' "$control/$sources/C18Openings.kt"
        grep -Fq 'firstAudioMs=' "$control/$sources/C18Openings.kt"
    fi
    (
        cd "$control"
        python3 native/usenet/scripts/fetch_prebuilts.py
        git diff --exit-code -- app/src/main app/build.gradle.kts app/libs gradle
        sha256sum --check "$results/media.sha256"
    )
}

assemble_lab() {
    local output="$RUNNER_TEMP/tcl-assemble.log"
    if ! "${gradle[@]}" :app:assembleFullDebugAndroidTest 2>&1 | tee "$output"; then
        grep -Eq 'repo.maven.apache.org.*status code 429' "$output" || return 1
        # Use Google's Maven Central mirror only on a rate-limited runner, including the control.
        local mirror="$RUNNER_TEMP/tcl-mirror.gradle"
        cat > "$mirror" <<'GROOVY'
beforeSettings { settings ->
    [settings.pluginManagement.repositories, settings.dependencyResolutionManagement.repositories].each { repos ->
        repos.withType(MavenArtifactRepository).all { repository ->
            if (repository.url?.host == 'repo.maven.apache.org') {
                repository.url = URI.create('https://maven-central.storage-download.googleapis.com/maven2/')
            }
        }
    }
}
GROOVY
        gradle+=(--init-script "$mirror")
        "${gradle[@]}" :app:assembleFullDebugAndroidTest
    fi
    local apk
    apk=$(find app/build/outputs/apk/androidTest -name '*.apk' -print -quit)
    test -n "$apk"
    unzip -p "$apk" assets/c17-vod.mp4 | cmp - "$assets/c17-vod.mp4"
}

run_lab() {
    local out="$results/$1" selected="$2" rc=0 logger
    mkdir -p "$out"
    local expected="$GITHUB_SHA" mode=true code=1104
    if [[ "$PWD" == "$control" ]]; then expected=$base; code=1103; fi
    if [[ "$1" == */off || "$1" == *-off ]]; then mode=false; fi
    git rev-parse HEAD > "$out/revision.txt"
    test "$(cat "$out/revision.txt")" = "$expected" || return 1
    sha256sum --check "$results/media.sha256" > "$out/media-check.txt" || return 1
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
            grep -Fq "code=$code " "$out/installation.txt" || return 1
            if [[ "$expected" == "$GITHUB_SHA" ]]; then
                grep -F "trial=$1 enabled=$mode" "$out/observations.txt" >> "$out/installation.txt" || return 1
            fi
            return "$rc"
        fi
    done
    echo 'No installed base APK matches this checkout' >&2
    return 1
}
vod_methods=$(sed -n 's/^    fun \(c17[A-Za-z0-9]*\)().*/\1/p' "$fixture" | sed "s/^/$package.ProductionPlaybackRecoveryTest#/" | paste -sd ,)
test -n "$vod_methods"
