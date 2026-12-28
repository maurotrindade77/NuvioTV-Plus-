#!/usr/bin/env bash
# Source from the temporary Android TV job only.
set -euo pipefail
[[ "$GITHUB_ACTIONS" == true && "$GITHUB_REF" == refs/heads/nuviotv-tv-p755 ]]
root=$PWD
git rev-parse 'HEAD^{tree}' > "$results/tree.txt"
"${adb[@]}" shell getprop ro.build.version.sdk > "$results/android-sdk.txt"
base=29fac4b50d69e1940efb59d77d3d581cc9235753
control_code=1127
if [[ "$C17_LAB" == range ]]; then
    # Published C43, with the C44 VOD fixture injected only in the test APK.
    base=3831161c7576073fc2da7b031e07a04524e1e1ed
    control_code=1128
elif [[ "$C17_LAB" == selector-A ]]; then
    base=b45d8c4d21190266155b19e99940cd7caaaf7704
    control_code=1106
fi
candidate_code=1128
if [[ "$TCL_LAB_STAGE" == baseline || "$TCL_LAB_STAGE" == calibration ]]; then
    git fetch --no-tags --depth=1 origin "$base"
    git diff --exit-code "$base" -- app/src/main app/build.gradle.kts gradle
    candidate_code=$control_code
fi
control="$RUNNER_TEMP/tcl-control"
fixture=app/src/androidTest/java/com/nuvio/tv/ui/screens/player/ProductionPlaybackRecoveryTest.kt
assets=app/src/androidTest/assets
package=com.nuvio.tv.ui.screens.player
gradle=(./gradlew --max-workers=2 -Pdebuggable=true -PtclUnsignedRelease=true)
media="$RUNNER_TEMP/synthetic-media"
(cd "$media" && sha256sum --check checksums.txt)
cp "$media"/c17-* "$assets/"
cp -r "$media/c20" "$assets/"
df -h "$RUNNER_TEMP"
date -u
if [[ "$C17_LAB" == main ]]; then
    # One-use TLS identity inside the instrumentation package only. No trust changes on the device.
    openssl req -x509 -newkey rsa:2048 -nodes -days 3 -subj /CN=localhost \
        -addext 'subjectAltName=DNS:localhost,IP:127.0.0.1,IP:::1' \
        -keyout "$RUNNER_TEMP/lab.pem" -outform DER -out "$assets/c20/cert.der" 2>/dev/null
    openssl pkcs8 -topk8 -nocrypt -in "$RUNNER_TEMP/lab.pem" -outform DER -out "$assets/c20/key.der"
fi
cp "$media/transport.json" "$results/"
sha256sum "$assets"/c17-* "$assets"/c20/*.mpd "$assets"/c20/*.m4s > "$results/media.sha256"

control_tree() {
    git fetch --no-tags --depth=1 origin "$base"
    git worktree add --detach "$control" "$base"
    test "$(git -C "$control" rev-parse HEAD)" = "$base"
    git -C "$control" rev-parse 'HEAD^{tree}' > "$results/control-tree.txt"
    cp "$assets"/c17-* "$control/$assets/"
    cp -r "$assets/c20" "$control/$assets/"
    cp local.dev.properties "$control/"
    local sources="${fixture%/*}"
    # Keep both test APKs on the same fixtures, including SportServer's study helpers.
    # Keep the older selector controls independent of the C44 episode fixture.
    local name
    local -a seek_cases=()
    if [[ "$C17_LAB" == range ]]; then seek_cases+=(C44VodSeekAndroidTest); fi
    for name in "${seek_cases[@]}" C32HeaderTest C27Study C28Study C24SportTest C24Beta8Policy C21RangeTest C21DurationTest \
                C17Live C18Openings ProductionPlaybackRecoveryTest C20UpgradeFixture; do
        cp "$sources/$name.kt" "$control/$sources/"
        cmp "$sources/$name.kt" "$control/$sources/$name.kt"
    done
    (
        cd "$control"
        for attempt in 1 2 3; do
            python3 native/usenet/scripts/fetch_prebuilts.py && break
            if [[ "$attempt" == 3 ]]; then exit 1; fi
            sleep "$((attempt * 5))"
        done
        git diff --exit-code -- app/src/main app/build.gradle.kts app/libs gradle
        sha256sum --check "$results/media.sha256"
    )
}

use_lab_mirror() {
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
}

assemble_lab() {
    local output="$RUNNER_TEMP/tcl-assemble.log"
    if ! "${gradle[@]}" :app:assembleFullDebugAndroidTest 2>&1 | tee "$output"; then
        grep -Eq 'repo.maven.apache.org.*status code 429|Could not find com.google.code.gson:gson:2\.10\.1' "$output" || return 1
        use_lab_mirror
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
    local expected="$GITHUB_SHA" mode=true code=$candidate_code
    case "$1" in
        *-A|*-B) [[ "$PWD" == "$control" ]] || return 1 ;;
        *) [[ "$PWD" == "$root" ]] || return 1 ;;
    esac
    if [[ "$PWD" == "$control" ]]; then expected=$base; code=$control_code; fi
    if [[ "$1" == *-B || "$1" == *-D ]]; then mode=false; fi
    git rev-parse HEAD > "$out/revision.txt"
    test "$(cat "$out/revision.txt")" = "$expected" || return 1
    sha256sum --check "$results/media.sha256" > "$out/media-check.txt" || return 1
    "${adb[@]}" logcat -b main -v brief -T 1 -s C18Lab:I C16Window:I C17Vod:I C44Vod:I C17Live:I C15Fixture:I C14Fixture:I A11Fixture:I C12Fixture:I > "$out/observations.txt" &
    logger=$!
    if [[ -d app/build/outputs/androidTest-results ]]; then
        find app/build/outputs/androidTest-results -name 'TEST-*.xml' -delete
    fi
    local connected=("-Pandroid.testInstrumentationRunnerArguments.class=$selected" \
        "-Pandroid.testInstrumentationRunnerArguments.meterState=$mode" \
        "-Pandroid.testInstrumentationRunnerArguments.listener=$package.C18Installed" \
        "-Pandroid.testInstrumentationRunnerArguments.trial=$1" :app:connectedFullDebugAndroidTest --rerun)
    local retry_download=false build_log="$RUNNER_TEMP/tcl-connected.log"
    "${gradle[@]}" "${connected[@]}" 2>&1 | tee "$build_log" || rc=$?
    # UTP resolves its host plugins lazily. Retry only pre-instrumentation download failures.
    if (( rc != 0 )) && ! grep -q ' INSTRUMENTATION_\|Starting [0-9].*tests on' "$build_log" &&
        ! grep -Fq "trial=$1 sha256=" "$out/observations.txt"; then
        if grep -Fq "Could not resolve all files for configuration ':app:_internal-unified-test-platform-" "$build_log" &&
            grep -Fq 'repo.maven.apache.org' "$build_log" && grep -Fq 'status code 429' "$build_log"; then
            use_lab_mirror
            retry_download=true
        elif grep -Fq "Execution failed for task ':app:downloadAudioSyncRuntime'" "$build_log" &&
            grep -Fq 'SocketTimeoutException: Read timed out' "$build_log"; then
            sleep 5
            retry_download=true
        fi
        if [[ "$retry_download" == true ]]; then
            rc=0
            "${gradle[@]}" "${connected[@]}" || rc=$?
        fi
    fi
    find app/build/outputs/androidTest-results -name 'TEST-*.xml' -exec cp {} "$out" \;
    kill "$logger" 2>/dev/null || true
    wait "$logger" || true
    test -s "$out/observations.txt" || return 1
    local app_apk digest
    for app_apk in app/build/outputs/apk/full/debug/*.apk; do
        digest=$(sha256sum "$app_apk" | cut -d ' ' -f1)
        if grep -F "trial=$1 sha256=$digest " "$out/observations.txt" > "$out/installation.txt"; then
            grep -Fq "code=$code " "$out/installation.txt" || return 1
            local apk testsha
            apk=$(find app/build/outputs/apk/androidTest -name '*.apk' -print -quit)
            testsha=$(sha256sum "$apk" | cut -d ' ' -f1)
            grep -Fq "testSha=$testsha " "$out/installation.txt" || return 1
            grep -F "trial=$1 enabled=$mode persisted=$mode at=" "$out/observations.txt" >> "$out/installation.txt" || return 1
            if [[ "$C17_LAB" == block-* || "$C17_LAB" == openings-* ]]; then
                local hashfile="$results/$code.sha"
                if [[ ! -e "$hashfile" ]]; then echo "$digest $testsha" > "$hashfile"; fi
                test "$(cat "$hashfile")" = "$digest $testsha" || return 1
            fi
            python3 "$root/scripts/c17/check-c20.py" "$out" "$selected" || return 1
            return "$rc"
        fi
    done
    echo 'No installed base APK matches this checkout' >&2
    return 1
}
vod_methods=$(sed -n 's/^    fun \(c17[A-Za-z0-9]*\)().*/\1/p' "$fixture" | sed "s/^/$package.ProductionPlaybackRecoveryTest#/" | paste -sd ,)
test -n "$vod_methods"

select_mode() {
    if [[ "$1" == A || "$1" == B ]]; then cd "$control"; else cd "$root"; fi
}

assemble_both() {
    control_tree
    cd "$control"
    assemble_lab
    cd "$root"
    assemble_lab
}
