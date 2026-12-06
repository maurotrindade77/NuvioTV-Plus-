#!/usr/bin/env bash
set -euo pipefail
umask 077

repo=maurotrindade77/NuvioTV-Plus-
branch=nuviotv-tv-p755
signer_tag=tcl-signing-v1
signing_env=tcl-p755-signing
certificate=0300b3a5a59c75a1facaffffc7cbc1a1ebbaeb6d322eecf33b87df7996c7d209
key_alias=nuvioplus-tcl-p755
work="${RUNNER_TEMP:?}/tcl-protected-release"
bt="${ANDROID_HOME:?}/build-tools/35.0.0"

fail() { printf '%s\n' "$*" >&2; exit 1; }

check_context() {
    [[ "${GITHUB_REPOSITORY:-}" == "$repo" && "${GITHUB_REF:-}" == "refs/tags/$signer_tag" &&
        "${GITHUB_REF_PROTECTED:-}" == true && "${GITHUB_EVENT_NAME:-}" == workflow_dispatch ]] ||
        fail "Run this workflow from the protected TCL signing tag."
    [[ "${TCL_MODE:-}" == probe || "${TCL_MODE:-}" == publish ]] || fail "Choose probe or publish."
}

check_environment() {
    gh api "repos/$repo/environments/$signing_env" |
        jq -e '.deployment_branch_policy.custom_branch_policies == true and
               any(.protection_rules[]; .type == "required_reviewers" and .prevent_self_review == true and
                   (.reviewers | map(.type + ":" + .reviewer.login)) == ["User:maurotrindade77"])' >/dev/null ||
        fail "Configure the owner review and selected-tag protection before using TCL signing."
    gh api "repos/$repo/environments/$signing_env/deployment-branch-policies" |
        jq -e --arg tag "$signer_tag" '.total_count == 1 and .branch_policies[0].type == "tag" and
                                    .branch_policies[0].name == $tag' >/dev/null ||
        fail "Only the trusted signer tag may deploy to the signing environment."
}

check_release_inputs() {
    [[ "${TCL_BUILD_RUN:-}" =~ ^[1-9][0-9]*$ &&
        "${TCL_SOURCE_SHA:-}" =~ ^[0-9a-f]{40}$ &&
        "${TCL_UNSIGNED_SHA256:-}" =~ ^[0-9a-f]{64}$ &&
        "${TCL_CANDIDATE_TAG:-}" =~ ^tcl-p755-candidato-[0-9]{2,}[a-z]?$ &&
        "${TCL_VERSION_CODE:-}" =~ ^[1-9][0-9]{0,9}$ ]] || fail "Invalid TCL release inputs."
    (( TCL_VERSION_CODE > 1093 )) || fail "The protected workflow only publishes versions newer than C09."
}

check_badging() {
    local apk="$1" suffix
    "$bt/aapt2" dump badging "$apk" > "$work/badging.txt"
    suffix=${TCL_CANDIDATE_TAG#tcl-p755-candidato-}
    grep -Eq "^package: name='com\.nuvioplus\.tv\.tclp755' versionCode='$TCL_VERSION_CODE' versionName='[^']+-tcl-c${suffix}'" "$work/badging.txt" ||
        fail "The APK package or version does not match the approved TCL release."
    grep -Fxq "native-code: 'arm64-v8a' 'armeabi-v7a' 'x86' 'x86_64'" "$work/badging.txt" ||
        fail "The APK must contain the four TCL FullRelease ABIs."
    if grep -Eq 'application-debuggable|android\.permission\.REQUEST_INSTALL_PACKAGES' "$work/badging.txt"; then
        fail "Unexpected debug or updater configuration in the TCL APK."
    fi
}

prepare() {
    check_environment
    mkdir -m 700 "$work"
    if [[ "$TCL_MODE" == probe ]]; then
        cat > "$work/AndroidManifest.xml" <<'EOF'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.nuvioplus.tv.tclp755.signingprobe" android:versionCode="1" android:versionName="1">
    <uses-sdk android:minSdkVersion="24" />
    <application android:hasCode="false" />
</manifest>
EOF
        "$bt/aapt2" link -I "$ANDROID_HOME/platforms/android-36/android.jar" \
            --manifest "$work/AndroidManifest.xml" -o "$work/unsigned.apk"
        return
    fi

    check_release_inputs
    gh api "repos/$repo/actions/runs/$TCL_BUILD_RUN" |
        jq -e --arg sha "$TCL_SOURCE_SHA" --arg branch "$branch" --arg repo "$repo" \
            '.head_sha == $sha and .head_branch == $branch and .head_repository.full_name == $repo and
             .conclusion == "success" and .event == "workflow_dispatch" and
             .path == ".github/workflows/pr-full-debug-build.yml"' >/dev/null ||
        fail "The approved revision has no matching successful TCL workflow run."
    gh api "repos/$repo/actions/runs/$TCL_BUILD_RUN/jobs" |
        jq -e 'any(.jobs[]; .name == "Build and test unsigned TCL FullRelease" and .conclusion == "success" and
               any(.steps[]; .name == "Verify TMDB from the minified TCL APK" and .conclusion == "success"))' >/dev/null ||
        fail "The expected TCL build and public configuration checks did not pass."
    local artifact
    artifact=$(gh api "repos/$repo/actions/runs/$TCL_BUILD_RUN/artifacts" |
        jq -er '[.artifacts[] | select(.name == "tcl-full-release-unsigned" and .expired == false)] |
                if length == 1 then .[0].id else error("Expected one unsigned TCL artifact") end')
    gh api "repos/$repo/actions/artifacts/$artifact/zip" > "$work/artifact.zip"
    python3 - "$work" "$TCL_SOURCE_SHA" "$TCL_UNSIGNED_SHA256" <<'PY'
import hashlib
import shutil
import sys
from pathlib import Path
from zipfile import ZipFile

work, revision, digest = Path(sys.argv[1]), sys.argv[2], sys.argv[3]
apk = "tcl-full-release-unsigned.apk"
with ZipFile(work / "artifact.zip") as archive:
    if sorted(archive.namelist()) != sorted((apk, "revision.txt", "sha256.txt")):
        sys.exit("Unexpected files in the unsigned build artifact.")
    if any(archive.getinfo(name).file_size > 128 for name in ("revision.txt", "sha256.txt")):
        sys.exit("Invalid build receipt.")
    if archive.read("revision.txt").decode().strip() != revision:
        sys.exit("The artifact revision differs from the approved commit.")
    if archive.read("sha256.txt").decode().split() != [digest, apk]:
        sys.exit("The artifact receipt differs from the approved APK hash.")
    with archive.open(apk) as source, (work / "unsigned.apk").open("xb") as output:
        shutil.copyfileobj(source, output)
with (work / "unsigned.apk").open("rb") as source:
    if hashlib.file_digest(source, "sha256").hexdigest() != digest:
        sys.exit("Unsigned APK checksum mismatch.")
PY
    rm -- "$work/artifact.zip"
    check_badging "$work/unsigned.apk"
}

sign() (
    [[ -n "${TCL_SIGNING_P12_BASE64:-}" && -n "${TCL_SIGNING_PASSWORD:-}" ]] ||
        fail "The required environment secrets are missing."
    if [[ "$TCL_MODE" == publish ]]; then
        check_release_inputs
        printf '%s  %s\n' "$TCL_UNSIGNED_SHA256" "$work/unsigned.apk" | sha256sum --check --status
    fi
    private=$(mktemp -d "$work/private.XXXXXX")
    trap 'rm -rf -- "$private"' EXIT
    printf '%s' "$TCL_SIGNING_P12_BASE64" | base64 --decode > "$private/key.p12"
    unset TCL_SIGNING_P12_BASE64
    "$bt/zipalign" -P 16 -f 4 "$work/unsigned.apk" "$private/aligned.apk"
    "$bt/apksigner" sign --ks "$private/key.p12" --ks-type PKCS12 --ks-key-alias "$key_alias" \
        --ks-pass env:TCL_SIGNING_PASSWORD --key-pass env:TCL_SIGNING_PASSWORD \
        --v4-signing-enabled false --out "$private/signed.apk" "$private/aligned.apk"
    unset TCL_SIGNING_PASSWORD
    "$bt/apksigner" verify --verbose --print-certs "$private/signed.apk" > "$private/certificate.txt"
    grep -Fxq "Signer #1 certificate SHA-256 digest: $certificate" "$private/certificate.txt" &&
        grep -Fxq 'Number of signers: 1' "$private/certificate.txt" ||
        fail "The signing certificate does not match the original TCL identity."
    "$bt/zipalign" -c -P 16 4 "$private/signed.apk"
    printf 'TCL signature verified with certificate %s.\n' "$certificate" | tee -a "${GITHUB_STEP_SUMMARY:?}"
    if [[ "$TCL_MODE" == publish ]]; then
        check_badging "$private/signed.apk"
        mv "$private/signed.apk" "$work/signed.apk"
    fi
)

publish() {
    [[ "$TCL_MODE" == publish ]] || fail "A signing probe never publishes an APK."
    check_release_inputs
    local label file digest size id url minimum asset
    label=${TCL_CANDIDATE_TAG#tcl-p755-candidato-}
    file="NuvioTV-Plus-TCL-P755-Candidato-${label^^}.apk"
    mv "$work/signed.apk" "$work/$file"
    digest=$(sha256sum "$work/$file" | cut -d ' ' -f1)
    size=$(stat -c '%s' "$work/$file")
    minimum=$({
        printf '%s\n' 1093
        gh api --paginate "repos/$repo/releases?per_page=100" --jq '.[] |
            select(.draft == false and (.tag_name | startswith("tcl-p755-candidato-"))) |
            (.body // "") | scan("(?m)^TCL_VERSION_CODE=([0-9]{1,10})$") | .[0]'
    } | sort -n | tail -1)
    (( TCL_VERSION_CODE > minimum )) || fail "Use a versionCode newer than the previously published TCL APKs."
    if gh release view "$TCL_CANDIDATE_TAG" --repo "$repo" >/dev/null 2>&1; then
        fail "This TCL release already exists. Review the draft before trying again."
    fi
    printf 'TCL FullRelease · %s\n\nAPK SHA-256: `%s`\n\nTCL_VERSION_CODE=%s\n' \
        "$TCL_SOURCE_SHA" "$digest" "$TCL_VERSION_CODE" > "$work/notes.md"
    gh release create "$TCL_CANDIDATE_TAG" --repo "$repo" --target "$TCL_SOURCE_SHA" --draft --prerelease \
        --title "NuvioTV Plus TCL P755 · Candidato ${label^^}" --notes-file "$work/notes.md"
    gh release upload "$TCL_CANDIDATE_TAG" "$work/$file" --repo "$repo"
    asset="(.assets | length) == 1 and (.assets[0] | .name == \"$file\" and .size == $size and .digest == \"sha256:$digest\")"
    for _ in {1..5}; do
        id=$(gh api "repos/$repo/releases" --jq ".[] |
             select(.tag_name == \"$TCL_CANDIDATE_TAG\" and .draft and .target_commitish == \"$TCL_SOURCE_SHA\") | .id")
        if [[ -n "$id" && "$(gh api "repos/$repo/releases/$id" --jq "$asset")" == true ]]; then
            break
        fi
        sleep 3
    done
    [[ -n "$id" && "$(gh api "repos/$repo/releases/$id" --jq "$asset")" == true ]] ||
        fail "The uploaded draft APK checksum could not be verified."
    gh release edit "$TCL_CANDIDATE_TAG" --repo "$repo" --draft=false --prerelease --latest=false
    [[ "$(gh api "repos/$repo/git/ref/tags/$TCL_CANDIDATE_TAG" --jq '.object.sha')" == "$TCL_SOURCE_SHA" ]]
    [[ "$(gh api "repos/$repo/releases/$id" --jq "$asset and (.draft == false)")" == true ]]
    url="https://github.com/$repo/releases/download/$TCL_CANDIDATE_TAG/$file"
    curl --silent --show-error --fail --head --location --retry 2 --max-time 30 "$url" >/dev/null
    printf '[Download TCL FullRelease](%s)\n\nSHA-256: `%s`\n' "$url" "$digest" | tee -a "$GITHUB_STEP_SUMMARY"
}

check_context
case "${1:-}" in
    prepare) prepare ;;
    sign) sign ;;
    publish) publish ;;
    *) fail "Expected prepare, sign or publish." ;;
esac
