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
from verify_tcl_abi import verify_abi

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


def download_signed_artifact(repository, manifest, directory, assets, signer_ref):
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
    if signer_ref == "tcl-signing-v4":
        jobs = json.loads(subprocess.check_output(["gh", "api", run_endpoint + "/jobs"]))
        if run.get("triggering_actor", {}).get("login") != "maurotrindade77" or not any(
            job["name"] == "Protected TCL signing and distribution" and job["conclusion"] == "success"
            for job in jobs["jobs"]
        ):
            raise ValueError("The owner's protected signing job did not succeed")
    artifacts = json.loads(subprocess.check_output(["gh", "api", run_endpoint + "/artifacts"]))
    artifact, = [entry for entry in artifacts["artifacts"]
                 if entry["name"] == "tcl-full-release-signed" and not entry["expired"]]
    archive = directory / "signed-artifact.zip"
    with archive.open("wb") as download:
        subprocess.run(["gh", "api", f"repos/{repository}/actions/artifacts/{artifact['id']}/zip"],
                       stdout=download, check=True)
    with ZipFile(archive) as signed:
        if sorted(signed.namelist()) != sorted((*assets, "revision.txt", "sha256.txt")):
            raise ValueError("Unexpected files in the signed artifact")
        if signed.getinfo("revision.txt").file_size > 128 or signed.getinfo("sha256.txt").file_size > 256:
            raise ValueError("Invalid signing receipt")
        if signed.read("revision.txt").decode().strip() != manifest["build_sha"]:
            raise ValueError("The signed artifact revision differs from the release target")
        recorded = sorted(line.split() for line in signed.read("sha256.txt").decode().splitlines())
        expected = sorted([asset["sha256"], name] for name, asset in assets.items())
        if recorded != expected:
            raise ValueError("The signed artifact digests differ from the upload request")
        for name, asset in assets.items():
            if signed.getinfo(name).file_size != asset["size"]:
                raise ValueError(f"The signed artifact size differs: {name}")
            with signed.open(name) as source, (directory / name).open("xb") as output:
                shutil.copyfileobj(source, output)


def verify_signed_apk(apk, asset, revision, abi=None, version_code=None, candidate=None):
    with apk.open("rb") as source:
        digest = hashlib.file_digest(source, "sha256").hexdigest()
    if digest != asset["sha256"] or apk.stat().st_size != asset["size"]:
        raise ValueError(f"The APK differs from the signed candidate: {apk.name}")
    if abi:
        if version_code is None:
            verify_arm32(apk)
        else:
            verify_abi(apk, abi)
        sdk = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "35.0.0"
        certificate = subprocess.check_output([sdk / "apksigner", "verify", "--verbose", "--print-certs", apk],
                                              text=True).splitlines()
        if "Number of signers: 1" not in certificate or (
            f"Signer #1 certificate SHA-256 digest: {TCL_CERTIFICATE}" not in certificate
        ):
            raise ValueError("The APK certificate differs from the C12 certificate")
        if version_code is not None:
            subprocess.run([sdk / "zipalign", "-c", "-P", "16", "4", apk], check=True)
            badging = subprocess.check_output([sdk / "aapt2", "dump", "badging", apk], text=True)
            if not re.search(
                r"^package: name='com\.nuvioplus\.tv\.tclp755' "
                rf"versionCode='{version_code}' versionName='[^']+-tcl-c{candidate}'", badging, re.M
            ) or f"native-code: '{abi}'" not in badging.splitlines():
                raise ValueError(f"Unexpected TCL identity or ABI: {apk.name}")
            if re.search(r"application-debuggable|android\.permission\.REQUEST_INSTALL_PACKAGES", badging):
                raise ValueError(f"Unexpected debug or updater configuration: {apk.name}")
    with ZipFile(apk) as package:
        vcs, = [name for name in package.namelist() if name.endswith("version-control-info.textproto")]
        if revision.encode() not in package.read(vcs):
            raise ValueError("The APK build revision differs from the release target")


def uploaded_assets(release, assets):
    seen = set()
    for server_asset in release["assets"]:
        name = server_asset["name"]
        if name not in assets or name in seen:
            raise ValueError(f"Unexpected release asset: {name}")
        expected = assets[name]
        if (server_asset["state"] != "uploaded" or server_asset["digest"] != f"sha256:{expected['sha256']}"
                or server_asset["size"] != expected["size"]):
            raise ValueError(f"GitHub reports a different size, digest or state: {name}")
        seen.add(name)
    return seen


def attach_current_candidate(repository, manifest, release_id, release, label):
    tag, revision = manifest["tag"], manifest["build_sha"]
    match = re.search(r"(?m)^TCL_VERSION_CODE=([1-9][0-9]{0,9})$", release["body"] or "")
    if not match or int(match[1]) <= 1102 or "signing_run" not in manifest or "pieces" in manifest:
        raise ValueError("C18+ requires the approved version code and a protected signing artifact")
    tag_sha = subprocess.check_output([
        "gh", "api", f"repos/{repository}/git/ref/tags/{tag}", "--jq",
        '.object | select(.type == "commit") | .sha',
    ], text=True).strip()
    if tag_sha != revision:
        raise ValueError("The release tag does not point to the built revision")
    filename = manifest["asset"]
    assets = {filename: manifest}
    abis = {filename: "armeabi-v7a"}
    if "arm64" in manifest:
        arm64 = manifest["arm64"]
        name = filename.removesuffix(".apk") + "-ARM64.apk"
        if arm64["asset"] != name:
            raise ValueError("Unexpected ARM64 asset name")
        assets[name] = arm64
        abis[name] = "arm64-v8a"
    for asset in assets.values():
        if not re.fullmatch(r"[0-9a-f]{64}", asset["sha256"]) or type(asset["size"]) is not int or asset["size"] <= 0:
            raise ValueError("Invalid TCL APK size or SHA-256")
    publish = manifest.get("publish", False)
    if type(publish) is not bool:
        raise ValueError("publish must be a boolean")
    attached = uploaded_assets(release, assets)
    if not release["draft"]:
        if publish and attached == assets.keys():
            print(f"{tag} is already published with the verified APK digests.")
            return
        raise ValueError("Expected a draft TCL pre-release")
    with TemporaryDirectory() as work:
        directory = Path(work)
        download_signed_artifact(repository, manifest, directory, assets, "tcl-signing-v4")
        for name, asset in assets.items():
            verify_signed_apk(directory / name, asset, revision, abis[name], match[1], label)
        for name in assets.keys() - attached:
            subprocess.run(["gh", "release", "upload", tag, str(directory / name), "--repo", repository], check=True)
    if uploaded_assets(release_metadata(repository, release_id), assets) != assets.keys():
        raise ValueError("The draft does not contain the complete verified set of APKs")
    if publish:
        subprocess.run(["gh", "release", "edit", tag, "--draft=false", "--prerelease", "--repo", repository],
                       check=True)
        published = release_metadata(repository, release_id)
        if published["draft"] or not published["prerelease"] or uploaded_assets(published, assets) != assets.keys():
            raise ValueError("The published release differs from the approved draft")
    print(f"Verified {len(assets)} APK(s) for {tag} ({revision}).")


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
    if (not release["prerelease"] or release["tag_name"] != tag
            or release["target_commitish"] != build_sha):
        raise ValueError("The TCL pre-release does not match the APK revision")
    if int(candidate[1][:2]) >= 18:
        attach_current_candidate(repository, manifest, release_id, release, candidate[1])
        return
    if not release["draft"]:
        raise ValueError("Expected a draft TCL pre-release")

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
            download_signed_artifact(repository, manifest, Path(directory), {filename: manifest},
                                     "tcl-signing-v3" if arm32 else "tcl-signing-v2")
        else:
            # Retrieve the transfer chunks as unreferenced Git blobs. They never enter branch history.
            with apk.open("wb") as output:
                for object_id in manifest["pieces"]:
                    output.write(git_blob(repository, object_id))
        verify_signed_apk(apk, manifest, build_sha, "armeabi-v7a" if arm32 else None)
        subprocess.run(["gh", "release", "upload", tag, str(apk), "--repo", repository], check=True)

    release = release_metadata(repository, release_id)
    asset, = [asset for asset in release["assets"] if asset["name"] == filename]
    if asset["state"] != "uploaded" or asset["digest"] != expected_digest or asset["size"] != manifest["size"]:
        raise ValueError("GitHub reports a different size or digest for the uploaded APK")
    print(f"Uploaded {filename} for {build_sha}: {expected_digest}")


if __name__ == "__main__":
    main()
