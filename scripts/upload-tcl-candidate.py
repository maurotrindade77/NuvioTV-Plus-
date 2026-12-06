#!/usr/bin/env python3
"""Attach an already signed, byte-verified candidate APK to its GitHub release draft."""

import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile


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


def main():
    repository = os.environ["GITHUB_REPOSITORY"]
    multilaser_manifest = os.environ.get("MULTILASER_CANDIDATE_MANIFEST")
    manifest_id = multilaser_manifest or os.environ["TCL_CANDIDATE_MANIFEST"]
    manifest = json.loads(git_blob(repository, manifest_id))
    tag, build_sha = manifest["tag"], manifest["build_sha"]
    edition = "multilaser-tl042" if multilaser_manifest else "tcl-p755"
    candidate = re.fullmatch(rf"{edition}-candidato-(\d{{2}})", tag)
    if candidate is None or not re.fullmatch(r"[0-9a-f]{40}", build_sha):
        raise ValueError("Invalid candidate tag or build revision")
    asset_edition = "Multilaser-TL042" if multilaser_manifest else "TCL-P755"
    filename = f"NuvioTV-Plus-{asset_edition}-Candidato-{candidate[1]}.apk"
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
        raise ValueError("The release draft does not match the APK revision")

    expected_digest = f"sha256:{manifest['sha256']}"
    for asset in release["assets"]:
        if asset["name"] == filename:
            if asset["state"] == "uploaded" and asset["digest"] == expected_digest and asset["size"] == manifest["size"]:
                print(f"The verified APK is already attached to {tag}.")
                return
            raise ValueError("The draft already contains a different asset with this name")

    with TemporaryDirectory() as directory:
        apk = Path(directory) / filename
        # Retrieve the transfer chunks as unreferenced Git blobs. They never enter branch history.
        with apk.open("wb") as output:
            for object_id in manifest["pieces"]:
                output.write(git_blob(repository, object_id))
        with apk.open("rb") as source:
            digest = hashlib.file_digest(source, "sha256").hexdigest()
        if digest != manifest["sha256"] or apk.stat().st_size != manifest["size"]:
            raise ValueError("The reconstructed APK differs from the signed candidate")
        with ZipFile(apk) as package:
            vcs, = [name for name in package.namelist() if name.endswith("version-control-info.textproto")]
            if build_sha.encode() not in package.read(vcs):
                raise ValueError("The APK build revision differs from the release target")
        if multilaser_manifest:
            tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0"
            verification = subprocess.check_output(
                [tools / "apksigner", "verify", "--verbose", "--print-certs", apk], text=True
            )
            approved = (Path(__file__).resolve().parents[1] / "gradle/multilaser-signing.sha256").read_text().strip()
            certificates = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})", verification)
            if certificates != [approved] or "APK Signature Scheme v2): true" not in verification:
                raise ValueError("The Multilaser APK lacks the approved v2 signature")
        subprocess.run(["gh", "release", "upload", tag, str(apk), "--repo", repository], check=True)

    release = release_metadata(repository, release_id)
    asset, = [asset for asset in release["assets"] if asset["name"] == filename]
    if asset["state"] != "uploaded" or asset["digest"] != expected_digest or asset["size"] != manifest["size"]:
        raise ValueError("GitHub reports a different size or digest for the uploaded APK")
    print(f"Uploaded {filename} for {build_sha}: {expected_digest}")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as error:
        print(f"::error::Candidate transfer command {Path(error.cmd[0]).name} {error.cmd[1]} "
              f"failed with exit code {error.returncode}.")
        raise
    except (ValueError, OSError) as error:
        print(f"::error::Candidate transfer verification failed: {error}")
        raise
