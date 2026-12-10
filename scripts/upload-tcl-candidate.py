#!/usr/bin/env python3
"""Attach an already signed, byte-verified TCL APK to its GitHub release draft."""

import base64
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile

from verify_tcl_arm32 import verify_arm32

TCL_CERTIFICATE = "d5cee02485d25b4f526ba1a86b7f2c33aa667ffef11f0c170f533a23ce816a2d"


def git_blob(repository, object_id):
    if not re.fullmatch(r"[0-9a-f]{40}", object_id):
        raise ValueError("Invalid Git blob SHA")
    endpoint = f"repos/{repository}/git/blobs/{object_id}"
    # Read bytes via JSON so the CLI only handles text, including for APKs with escape bytes.
    blob = json.loads(subprocess.check_output(["gh", "api", endpoint]))
    if blob["encoding"] != "base64":
        raise ValueError("Unexpected Git blob encoding")
    data = base64.b64decode("".join(blob["content"].splitlines()), validate=True)
    git_sha = hashlib.sha1(f"blob {len(data)}\0".encode() + data).hexdigest()
    if git_sha != object_id or len(data) != blob["size"]:
        raise ValueError("Git blob checksum or size mismatch")
    return data


def release_metadata(repository, release_id):
    return json.loads(subprocess.check_output(["gh", "api", f"repos/{repository}/releases/{release_id}"]))


def download_signed_artifact(repository, manifest, apk, signer_ref):
    run_id = int(manifest["signing_run"])
    run_endpoint = f"repos/{repository}/actions/runs/{run_id}"
    signer_sha = subprocess.check_output([
        "gh", "api", f"repos/{repository}/git/ref/tags/{signer_ref}", "--jq", ".object.sha",
    ], text=True).strip()
    run = json.loads(subprocess.check_output(["gh", "api", run_endpoint]))
    if (run["head_sha"] != signer_sha or run["head_branch"] != signer_ref
            or run["head_repository"]["full_name"] != repository or run["conclusion"] != "success"
            or run["event"] != "workflow_dispatch" or run["actor"]["login"] != "maurotrindade77"
            or run["path"] != ".github/workflows/pr-full-debug-build.yml"):
        raise ValueError("The signed artifact must come from the successful protected signer")
    artifacts = json.loads(subprocess.check_output(["gh", "api", run_endpoint + "/artifacts"]))
    artifact, = [entry for entry in artifacts["artifacts"]
                 if entry["name"] == "tcl-full-release-signed" and not entry["expired"]]
    archive = apk.with_name("signed-artifact.zip")
    with archive.open("wb") as download:
        subprocess.run(["gh", "api", f"repos/{repository}/actions/artifacts/{artifact['id']}/zip"],
                       stdout=download, check=True)
    with ZipFile(archive) as signed:
        if sorted(signed.namelist()) != sorted((apk.name, "revision.txt", "sha256.txt")):
            raise ValueError("Unexpected files in the signed artifact")
        if signed.read("revision.txt").decode().strip() != manifest["build_sha"]:
            raise ValueError("The signed artifact revision differs from the release target")
        if signed.read("sha256.txt").decode().split() != [manifest["sha256"], apk.name]:
            raise ValueError("The signed artifact digest differs from the upload request")
        with signed.open(apk.name) as source, apk.open("xb") as output:
            shutil.copyfileobj(source, output)


def main():
    repository = os.environ["GITHUB_REPOSITORY"]
    manifest = json.loads(git_blob(repository, os.environ["TCL_CANDIDATE_MANIFEST"]))
    tag, build_sha = manifest["tag"], manifest["build_sha"]
    candidate = re.fullmatch(r"tcl-p755-candidato-(\d{2}[a-z]?)", tag)
    if candidate is None or not re.fullmatch(r"[0-9a-f]{40}", build_sha):
        raise ValueError("Invalid TCL candidate tag or build revision")
    filename = f"NuvioTV-Plus-TCL-P755-Candidato-{candidate[1].upper()}.apk"
    arm32 = int(candidate[1][:2]) >= 13
    if arm32 and "signing_run" not in manifest:
        raise ValueError("TCL ARM32 releases require the protected signing artifact")
    if manifest["asset"] != filename or not re.fullmatch(r"[0-9a-f]{64}", manifest["sha256"]):
        raise ValueError("Invalid TCL APK name or SHA-256")
    workflow_sha = os.environ["GITHUB_SHA"]
    comparison = subprocess.check_output([
        "gh", "api", f"repos/{repository}/compare/{build_sha}...{workflow_sha}", "--jq", ".status",
    ], text=True).strip()
    if comparison not in {"ahead", "identical"}:
        raise ValueError("The APK build revision is outside the workflow branch history")

    release_id = int(manifest["release_id"])
    release = release_metadata(repository, release_id)
    if (not release["draft"] or not release["prerelease"] or release["tag_name"] != tag
            or release["target_commitish"] != build_sha):
        raise ValueError("The TCL release draft does not match the APK revision")

    expected_digest = f"sha256:{manifest['sha256']}"
    if release["assets"] and [asset["name"] for asset in release["assets"]] != [filename]:
        raise ValueError("The TCL release must contain a single APK")
    for asset in release["assets"]:
        if asset["name"] == filename:
            if asset["state"] == "uploaded" and asset["digest"] == expected_digest and asset["size"] == manifest["size"]:
                print(f"The verified APK is already attached to {tag}.")
                return
            raise ValueError("The draft already contains a different asset with this name")

    with TemporaryDirectory() as directory:
        apk = Path(directory) / filename
        if "signing_run" in manifest:
            download_signed_artifact(repository, manifest, apk, "tcl-signing-v3" if arm32 else "tcl-signing-v2")
        else:
            # Retrieve the transfer chunks as unreferenced Git blobs. They never enter branch history.
            with apk.open("wb") as output:
                for object_id in manifest["pieces"]:
                    output.write(git_blob(repository, object_id))
        with apk.open("rb") as source:
            digest = hashlib.file_digest(source, "sha256").hexdigest()
        if digest != manifest["sha256"] or apk.stat().st_size != manifest["size"]:
            raise ValueError("The APK differs from the signed candidate")
        if arm32:
            verify_arm32(apk)
            sdk = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "35.0.0"
            certificate = subprocess.check_output([sdk / "apksigner", "verify", "--verbose", "--print-certs", apk],
                                                  text=True).splitlines()
            if "Number of signers: 1" not in certificate or (
                f"Signer #1 certificate SHA-256 digest: {TCL_CERTIFICATE}" not in certificate
            ):
                raise ValueError("The APK certificate differs from the C12 certificate")
        with ZipFile(apk) as package:
            vcs, = [name for name in package.namelist() if name.endswith("version-control-info.textproto")]
            if build_sha.encode() not in package.read(vcs):
                raise ValueError("The APK build revision differs from the release target")
        subprocess.run(["gh", "release", "upload", tag, str(apk), "--repo", repository], check=True)

    release = release_metadata(repository, release_id)
    asset, = [asset for asset in release["assets"] if asset["name"] == filename]
    if asset["state"] != "uploaded" or asset["digest"] != expected_digest or asset["size"] != manifest["size"]:
        raise ValueError("GitHub reports a different size or digest for the uploaded APK")
    print(f"Uploaded {filename} for {build_sha}: {expected_digest}")


if __name__ == "__main__":
    main()
