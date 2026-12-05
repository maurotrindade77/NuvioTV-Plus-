#!/usr/bin/env bash
set -euo pipefail

baseline=6712857c614ee663afadf2bfafec404d75e3a766
branch=refs/heads/nuviotv-tv-multilaser-tl042
[[ "$GITHUB_REF" == "$branch" && "$(git rev-parse HEAD)" == "$GITHUB_SHA" ]]
git merge-base --is-ancestor "$baseline" HEAD

stage="$RUNNER_TEMP/multilaser"
c07="$stage/c07.apk"
upstream="$stage/upstream.apk"
debug_store="$stage/ci-debug.jks"
build_tools="$ANDROID_HOME/build-tools/36.0.0"
apk=app/build/outputs/apk/full/release/app-full-universal-release.apk
gradle_args=(--max-workers=2 --stacktrace)

debug_signing() {
    export NUVIO_RELEASE_STORE_FILE="$debug_store"
    export NUVIO_RELEASE_KEY_ALIAS=androiddebugkey
    export NUVIO_RELEASE_KEY_PASSWORD=android
    export NUVIO_RELEASE_STORE_PASSWORD=android
}

run_gradle() {
    ./gradlew "${gradle_args[@]}" "$@"
}

case "${1:?Build phase required}" in
    prepare)
        umask 077
        mkdir -p "$stage"
        "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" \
            "platforms;android-36" "build-tools;36.0.0" "ndk;29.0.14206865"
        curl --fail --silent --show-error --location --retry 3 \
            https://github.com/NuvioMedia/NuvioTV/releases/download/1.2.0-beta.4/app-full-arm64-v8a-release.apk \
            --output "$upstream"
        printf '%s  %s\n' 33cebcc1ac185d209e8487638d1f7be30363dded013824416a9bd17f4470703e "$upstream" | sha256sum --check -
        python3 scripts/full-debug-backend.py prepare "$upstream" local.dev.properties
        if [[ -n "${LOCAL_PROPERTIES_BASE64:-}" ]]; then
            printf '%s' "$LOCAL_PROPERTIES_BASE64" | base64 --decode > local.properties
            sed -i -E '/^[[:space:]]*(sdk\.dir|ndk\.dir|NUVIO_SUPABASE_URL|NUVIO_SUPABASE_ANON_KEY|NUVIO_RELEASE_STORE_FILE|TMDB_API_KEY)[[:space:]]*[=:]/d' local.properties
        fi
        { printf '\n'; cat local.dev.properties; } >> local.properties
        if [[ "${TMDB_PUBLIC_CLIENT_KEY:-}" =~ ^[[:xdigit:]]{32}$ ]]; then
            printf 'TMDB_API_KEY=%s\n' "$TMDB_PUBLIC_CLIENT_KEY" >> local.properties
            printf '%s' "$TMDB_PUBLIC_CLIENT_KEY" > "$stage/tmdb-key"
        fi
        keytool -genkeypair -keystore "$debug_store" -storepass android -keypass android \
            -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" \
            -keyalg RSA -keysize 2048 -validity 10000
        git diff --exit-code "$baseline" HEAD -- app/libs
        sha256sum app/libs/*.aar >> "$GITHUB_STEP_SUMMARY"
        java -version
        ./gradlew --version
        python3 -m unittest discover -s tests -p usenet_prebuilts_test.py
        python3 native/usenet/scripts/fetch_prebuilts.py
        python3 native/usenet/scripts/check_prebuilts.py
        ;;
    baseline)
        # The captured run proved the same failures on the pinned C07 checkout.
        evidence_revision=11c42b0729392455b614f2b831a50045c8ff4423
        evidence_run=47575316207
        if [[ -n "${GH_TOKEN:-}" ]] && git diff --quiet "$evidence_revision" HEAD -- \
            app/src/test/java/com/nuvio/tv/core/network/CloudflareDnsClockTest.kt \
            app/src/test/java/com/nuvio/tv/ui/screens/player/ManifestPrefixDashTest.kt; then
            recorded="$(gh api "repos/$GITHUB_REPOSITORY/actions/runs/$evidence_run/jobs" --jq '[.jobs[].steps[] | select(.name == "Reproduce the DNS and DASH failures on C07" and .conclusion == "success")] | length' || true)"
            if [[ "$recorded" == 1 ]]; then
                printf 'C07 reproduced both expected failures in workflow %s with identical fixture files.\n' "$evidence_run" | tee -a "$GITHUB_STEP_SUMMARY"
                exit 0
            fi
        fi
        debug_signing
        original="$stage/c07-source"
        git worktree add --detach "$original" "$baseline"
        trap 'git worktree remove --force "$original"' EXIT
        cp local.properties local.dev.properties "$original/"
        for name in core/network/CloudflareDnsClockTest.kt ui/screens/player/ManifestPrefixDashTest.kt; do
            testfile="app/src/test/java/com/nuvio/tv/$name"
            cp "$testfile" "$original/$testfile"
        done
        (
            cd "$original"
            python3 native/usenet/scripts/fetch_prebuilts.py
            if run_gradle :app:testFullDebugUnitTest --tests '*CloudflareDnsClockTest' --tests '*ManifestPrefixDashTest'; then
                echo "C07 unexpectedly passed all of the new regression cases." >&2
                exit 1
            fi
        )
        python3 scripts/publish-multilaser-candidate.py baseline "$original/app/build/test-results/testFullDebugUnitTest" \
            >> "$GITHUB_STEP_SUMMARY"
        ;;
    debug)
        debug_signing
        run_gradle :app:testFullDebugUnitTest --tests '*PlayerPlaybackCommandTest' --tests '*CloudflareDnsClockTest' --tests '*ManifestPrefixDashTest' --tests '*PlaybackAvailabilityViewModelTest'
        run_gradle --continue :app:assembleFullDebug :app:assembleFullDebugAndroidTest :app:testFullDebugUnitTest
        ;;
    release-tests)
        debug_signing
        groups=(
            PlaybackRedirect PlaybackHttpConsent PlaybackHttpModePreference PlaybackNetworkingSslVerification
            MediaOriginPolicy SubtitleCredentialScope SubtitleRouting StreamSearchSessionCache StreamRepositoryPluginIsolation
            LiveWindowPlaybackRecovery HlsParameterSetInit PlayerMediaSourceFactory PlayerStartupPlaybackPolicy PlaybackFallbackCalls
            CloudflareDns ManifestPrefixDash RelativeSeekTarget PlayerScrubRates PlayerPlaybackCommand PlayerUserPlayIntent
            MemoryBudget ImagePreferenceWrite ContinueWatchingImageModel DeviceLocalPlayerPreferences ProfileSettingsSync
            VodCachePreparation ParallelRangeChunkLease ByteBufferRead TorrentMagnet NntpProvider UsenetEngineUrls
            ProxyHeadersProtocol LegacyAppUpdateCleanup
        )
        filters=()
        for group in "${groups[@]}"; do filters+=(--tests "*$group*"); done
        run_gradle :app:testFullReleaseUnitTest "${filters[@]}"
        ;;
    instrumented)
        adb install -r app/build/outputs/apk/full/debug/app-full-universal-debug.apk
        mapfile -t instrumentation < <(find app/build/outputs/apk/androidTest -type f -name '*.apk' | sort)
        [[ "${#instrumentation[@]}" -eq 1 ]]
        adb install -r "${instrumentation[0]}"
        test_package=$("$build_tools/aapt" dump badging "${instrumentation[0]}" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
        adb shell am instrument -w -r \
            -e class com.nuvio.tv.ui.screens.player.DashPreambleIntegrationTest,com.nuvio.tv.ui.components.ContinueWatchingCoilTest \
            "$test_package/androidx.test.runner.AndroidJUnitRunner" | tee "$stage/instrumentation.log"
        grep -q '^OK (' "$stage/instrumentation.log"
        grep -q '^INSTRUMENTATION_CODE: -1' "$stage/instrumentation.log"
        printf '\nAndroid instrumentation executed successfully.\n' >> "$GITHUB_STEP_SUMMARY"
        ;;
    release-code)
        # These tasks stop at build intermediates. Packaging still requires the distribution key.
        tasks="$(run_gradle :app:tasks --all)"
        selected=(:app:minifyFullReleaseWithR8)
        if grep -Eq '^optimizeFullReleaseResources([[:space:]]|$)' <<< "$tasks"; then
            selected+=(:app:optimizeFullReleaseResources)
        elif grep -Eq '^shrinkFullReleaseRes([[:space:]]|$)' <<< "$tasks"; then
            selected+=(:app:shrinkFullReleaseRes)
        fi
        run_gradle "${selected[@]}"
        mapping=app/build/outputs/mapping/fullRelease
        test -s "$mapping/mapping.txt"
        printf 'FullRelease compilation and R8 completed for %s.\n' "$GITHUB_SHA" | tee -a "$GITHUB_STEP_SUMMARY"
        sha256sum "$mapping/mapping.txt" | tee -a "$GITHUB_STEP_SUMMARY"
        if [[ -s "$mapping/resources.txt" ]]; then
            sha256sum "$mapping/resources.txt" | tee -a "$GITHUB_STEP_SUMMARY"
        fi
        ;;
    signed-release)
        required=(NUVIO_RELEASE_KEYSTORE_BASE64 NUVIO_RELEASE_KEY_ALIAS NUVIO_RELEASE_KEY_PASSWORD NUVIO_RELEASE_STORE_PASSWORD)
        missing=()
        for variable in "${required[@]}"; do
            if [[ -z "${!variable:-}" ]]; then missing+=("$variable"); fi
        done
        if (( ${#missing[@]} )); then
            printf 'Absent Actions signing secrets: %s\n' "${missing[*]}" >&2
            exit 1
        fi
        if [[ ! -s "$stage/tmdb-key" ]]; then
            echo "An approved TMDB_PUBLIC_CLIENT_KEY is required." >&2
            exit 1
        fi
        umask 077
        export NUVIO_RELEASE_STORE_FILE="$stage/distribution.jks"
        trap 'rm -f "$NUVIO_RELEASE_STORE_FILE"' EXIT
        printf '%s' "$NUVIO_RELEASE_KEYSTORE_BASE64" | base64 --decode > "$NUVIO_RELEASE_STORE_FILE"
        run_gradle :app:verifyMultilaserReleaseSigning :app:assembleFullRelease
        ;;
    publish)
        curl --fail --silent --show-error --location --retry 3 \
            https://github.com/maurotrindade77/NuvioTV-Plus-/releases/download/tcl-p755-candidato-07/NuvioTV-Plus-TCL-P755-Candidato-07.apk \
            --output "$c07"
        printf '%s  %s\n' c46ed491604843b7e002b6036fd88a303e05206dbb5896a1b1a3468726d48499 "$c07" | sha256sum --check -
        analyzer="$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer"
        python3 scripts/full-debug-backend.py verify "$upstream" "$apk"
        python3 scripts/verify-tmdb-collections.py "$analyzer" "$apk" --approved-client-key-file "$stage/tmdb-key"
        python3 scripts/publish-multilaser-candidate.py publish "$apk" "$c07" "$build_tools" "$analyzer"
        ;;
    *)
        echo "Unknown candidate build phase: $1" >&2
        exit 1
        ;;
esac
