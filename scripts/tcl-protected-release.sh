#!/usr/bin/env bash
set -euo pipefail
umask 077

repo=maurotrindade77/NuvioTV-Plus-
branch=nuviotv-tv-p755
signer_tag=tcl-signing-v4
signing_env=tcl-p755-signing
certificate=d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d
key_alias=nuvioplus-tcl-p755
work="${RUNNER_TEMP:?}/tcl-protected-release"
bt="${ANDROID_HOME:?}/build-tools/35.0.0"

fail() { printf '%s\n' "$*" >&2; exit 1; }

check_context() {
    [[ "${GITHUB_REPOSITORY:-}" == "$repo" && "${GITHUB_REF:-}" == "refs/tags/$signer_tag" &&
        "${GITHUB_REF_PROTECTED:-}" == true && "${GITHUB_EVENT_NAME:-}" == workflow_dispatch &&
        "${GITHUB_ACTOR:-}" == maurotrindade77 && "${GITHUB_TRIGGERING_ACTOR:-}" == maurotrindade77 ]] ||
        fail "The repository owner must dispatch this workflow from the protected TCL signing tag."
    [[ "${TCL_MODE:-}" == probe || "${TCL_MODE:-}" == publish ]] || fail "Choose probe or publish."
}

check_environment() {
    gh api "repos/$repo/environments/$signing_env" |
        jq -e '.can_admins_bypass == false and .deployment_branch_policy.custom_branch_policies == true' >/dev/null ||
        fail "Configure selected-tag protection without administrator bypass before using TCL signing."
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
    local candidate=${TCL_CANDIDATE_TAG#tcl-p755-candidato-}
    candidate=${candidate%[a-z]}
    (( 10#$candidate >= 18 && TCL_VERSION_CODE > 1102 )) ||
        fail "This signer only distributes C18 and later."
    [[ -z "${TCL_UNSIGNED_ARM64_SHA256:-}" || "$TCL_UNSIGNED_ARM64_SHA256" =~ ^[0-9a-f]{64}$ ]] ||
        fail "Invalid unsigned ARM64 digest."
}

check_badging() {
    local apk="$1" abi="$2" suffix
    "$bt/aapt2" dump badging "$apk" > "$work/badging.txt"
    suffix=${TCL_CANDIDATE_TAG#tcl-p755-candidato-}
    grep -Eq "^package: name='com\.nuvioplus\.tv\.tclp755' versionCode='$TCL_VERSION_CODE' versionName='[^']+-tcl-c${suffix}'" "$work/badging.txt" ||
        fail "The APK package or version does not match the approved TCL release."
    grep -Fxq "native-code: '$abi'" "$work/badging.txt" ||
        fail "The APK must contain only $abi native libraries."
    python3 "$RUNNER_TEMP/verify_tcl_abi.py" "$apk" "$abi"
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
    gh api "repos/$repo/git/ref/tags/$TCL_CANDIDATE_TAG" |
        jq -e --arg sha "$TCL_SOURCE_SHA" '.object.type == "commit" and .object.sha == $sha' >/dev/null ||
        fail "The release tag must point to the approved source revision."
    local minimum
    minimum=$({
        printf '%s\n' 1097
        gh api --paginate "repos/$repo/releases?per_page=100" --jq '.[] |
            select(.draft == false and (.tag_name | startswith("tcl-p755-candidato-"))) |
            (.body // "") | scan("(?m)^TCL_VERSION_CODE=([0-9]{1,10})$") | .[0]'
    } | sort -n | tail -1)
    (( TCL_VERSION_CODE > minimum )) || fail "Use a versionCode newer than the previously published TCL APKs."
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
    python3 - "$work" "$TCL_SOURCE_SHA" "$TCL_UNSIGNED_SHA256" "${TCL_UNSIGNED_ARM64_SHA256:-}" <<'PY'
import hashlib
import shutil
import sys
from pathlib import Path
from zipfile import ZipFile

work = Path(sys.argv[1])
revision, digest, arm64_digest = sys.argv[2:]
apks = {"tcl-full-release-unsigned.apk": (digest, "unsigned.apk")}
if arm64_digest:
    apks["tcl-full-release-unsigned-arm64.apk"] = (arm64_digest, "unsigned-arm64.apk")
with ZipFile(work / "artifact.zip") as archive:
    if sorted(archive.namelist()) != sorted((*apks, "revision.txt", "sha256.txt")):
        sys.exit("Unexpected files in the unsigned build artifact.")
    if archive.getinfo("revision.txt").file_size > 128 or archive.getinfo("sha256.txt").file_size > 256:
        sys.exit("Invalid build receipt.")
    if archive.read("revision.txt").decode().strip() != revision:
        sys.exit("The artifact revision differs from the approved commit.")
    approved = sorted([digest, apk] for apk, (digest, _) in apks.items())
    recorded = sorted(line.split() for line in archive.read("sha256.txt").decode().splitlines())
    if approved != recorded:
        sys.exit("The artifact receipt differs from the approved APK hashes.")
    for apk, (digest, name) in apks.items():
        path = work / name
        with archive.open(apk) as source, path.open("xb") as output:
            shutil.copyfileobj(source, output)
        with path.open("rb") as source:
            if hashlib.file_digest(source, "sha256").hexdigest() != digest:
                sys.exit(f"Unsigned APK checksum mismatch: {apk}")
PY
    rm -- "$work/artifact.zip"
    check_badging "$work/unsigned.apk" armeabi-v7a
    if [[ -n "${TCL_UNSIGNED_ARM64_SHA256:-}" ]]; then
        check_badging "$work/unsigned-arm64.apk" arm64-v8a
    fi
}

sign_apk() {
    local input="$1" output="$2" abi="$3"
    "$bt/zipalign" -P 16 -f 4 "$input" "$private/aligned.apk"
    "$bt/apksigner" sign --ks "$private/key.p12" --ks-type PKCS12 --ks-key-alias "$key_alias" \
        --ks-pass env:TCL_SIGNING_PASSWORD --key-pass env:TCL_SIGNING_PASSWORD \
        --v4-signing-enabled false --out "$output" "$private/aligned.apk"
    "$bt/apksigner" verify --verbose --print-certs "$output" > "$private/certificate.txt"
    grep -Fxq "Signer #1 certificate SHA-256 digest: $certificate" "$private/certificate.txt" &&
        grep -Fxq 'Number of signers: 1' "$private/certificate.txt" ||
        fail "The signing certificate does not match the current TCL identity."
    "$bt/zipalign" -c -P 16 4 "$output"
    if [[ "$TCL_MODE" == publish ]]; then
        check_badging "$output" "$abi"
    fi
    printf 'TCL %s signature verified with certificate %s.\n' "$abi" "$certificate" | tee -a "${GITHUB_STEP_SUMMARY:?}"
}

sign() (
    [[ -n "${TCL_SIGNING_P12_BASE64:-}" && -n "${TCL_SIGNING_PASSWORD:-}" ]] ||
        fail "The required environment secrets are missing."
    if [[ "$TCL_MODE" == publish ]]; then
        check_release_inputs
        printf '%s  %s\n' "$TCL_UNSIGNED_SHA256" "$work/unsigned.apk" | sha256sum --check --status
        if [[ -n "${TCL_UNSIGNED_ARM64_SHA256:-}" ]]; then
            printf '%s  %s\n' "$TCL_UNSIGNED_ARM64_SHA256" "$work/unsigned-arm64.apk" | sha256sum --check --status
        fi
    fi
    private=$(mktemp -d "$work/private.XXXXXX")
    trap 'rm -rf -- "$private"' EXIT
    printf '%s' "$TCL_SIGNING_P12_BASE64" | base64 --decode > "$private/key.p12"
    unset TCL_SIGNING_P12_BASE64
    sign_apk "$work/unsigned.apk" "$private/signed.apk" armeabi-v7a
    if [[ "$TCL_MODE" == publish && -n "${TCL_UNSIGNED_ARM64_SHA256:-}" ]]; then
        sign_apk "$work/unsigned-arm64.apk" "$private/signed-arm64.apk" arm64-v8a
    fi
    unset TCL_SIGNING_PASSWORD
    if [[ "$TCL_MODE" == publish ]]; then
        mv "$private/signed.apk" "$work/signed.apk"
        if [[ -n "${TCL_UNSIGNED_ARM64_SHA256:-}" ]]; then
            mv "$private/signed-arm64.apk" "$work/signed-arm64.apk"
        fi
    fi
)

export_signed() {
    [[ "$TCL_MODE" == publish ]] || fail "A signing probe never exports an APK."
    check_release_inputs
    local label file
    label=${TCL_CANDIDATE_TAG#tcl-p755-candidato-}
    label="NuvioTV-Plus-TCL-P755-Candidato-${label^^}"
    mkdir -m 700 "$work/export"
    mv -- "$work/signed.apk" "$work/export/$label.apk"
    if [[ -n "${TCL_UNSIGNED_ARM64_SHA256:-}" ]]; then
        mv -- "$work/signed-arm64.apk" "$work/export/$label-ARM64.apk"
    fi
    printf '%s\n' "$TCL_SOURCE_SHA" > "$work/export/revision.txt"
    (
        cd "$work/export"
        sha256sum ./*.apk | sed 's#  \./#  #' > sha256.txt
        while read -r digest file; do
            printf 'Signed `%s` SHA-256: `%s`\n' "$file" "$digest" >> "$GITHUB_STEP_SUMMARY"
        done < sha256.txt
    )
}

check_context
case "${1:-}" in
    prepare) prepare ;;
    sign) sign ;;
    export) export_signed ;;
    *) fail "Expected prepare, sign or export." ;;
esac
