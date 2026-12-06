#!/usr/bin/env python3
"""Verify the TL042 FullRelease and publish its immutable Candidate 01 asset."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import xml.etree.ElementTree as ET
from zipfile import ZipFile


REPOSITORY = "maurotrindade77/NuvioTV-Plus-"
BRANCH = "nuviotv-tv-multilaser-tl042"
BASELINE = "6712857c614ee663afadf2bfafec404d75e3a766"
TAG = "multilaser-tl042-candidato-01"
NAME = "NuvioTV-Plus-Multilaser-TL042-Candidato-01.apk"
PACKAGE = "com.nuvioplus.tv.multilasertl042"
CERTIFICATE_FILE = Path(__file__).resolve().parents[1] / "gradle/multilaser-signing.sha256"
ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}
ANDROID = "{http://schemas.android.com/apk/res/android}"
LAUNCHER_ACTIVITIES = {
    f"com.nuvio.tv.launcher.AppIcon{variant}"
    for variant in ("Default", "ArcticBlue", "Emerald", "RoseGold", "Copper", "Graphite")
}
VERSION = "1.2.0-beta.4-multilaser-c01"
TITLE = "NuvioTV Plus Multilaser TL042 — Candidato 01"


def require(condition, reason):
    if not condition:
        raise SystemExit(reason)


def run(*arguments):
    return subprocess.check_output(arguments, text=True).strip()


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def inventory(package):
    return {
        name: hashlib.sha256(package.read(name)).hexdigest()
        for name in package.namelist()
        if name.startswith("lib/") and name.endswith(".so")
    }


def release_mapping():
    canonical = Path("app/build/outputs/mapping/fullRelease/mapping.txt")
    if canonical.is_file():
        with canonical.open("rb") as source:
            require(source.readline().startswith(b"# compiler: R8"), "Invalid FullRelease R8 mapping")
        return digest(canonical), canonical
    mappings = {}
    for candidate in Path("app/build").rglob("mapping.txt"):
        if candidate.is_file():
            with candidate.open("rb") as source:
                is_r8 = source.readline().startswith(b"# compiler: R8")
            if is_r8:
                mappings[digest(candidate)] = candidate
    require(len(mappings) == 1, "Expected one distinct R8 mapping from the FullRelease build")
    return next(iter(mappings.items()))


def inspect(apk, baseline_apk, tools, analyzer, sha, mapping=None):
    certificate = CERTIFICATE_FILE.read_text(encoding="ascii").strip()
    require(re.fullmatch(r"[a-f0-9]{64}", certificate), "Invalid approved Multilaser certificate")
    run(tools / "zipalign", "-c", "-P", "16", "4", apk)
    signing = run(tools / "apksigner", "verify", "--verbose", "--print-certs", apk)
    fingerprints = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})", signing)
    require(fingerprints == [certificate], "The APK is missing the approved distribution signature")
    require("Verified using v2 scheme (APK Signature Scheme v2): true" in signing,
            "The APK is missing its v2 signature")
    for command, expected in (
        ("application-id", PACKAGE), ("version-name", VERSION),
        ("version-code", "1091"), ("min-sdk", "24"), ("target-sdk", "36"),
        ("debuggable", "false"),
    ):
        require(run(analyzer, "manifest", command, apk) == expected, f"Unexpected APK {command}")

    manifest = ET.fromstring(run(analyzer, "manifest", "print", apk))
    app = manifest.find("application")
    require(app is not None and app.get(ANDROID + "icon") and app.get(ANDROID + "banner"),
            "Missing application icon or banner")
    launchers = [activity for activity in app.findall("activity")
                 if activity.get(ANDROID + "name") in LAUNCHER_ACTIVITIES]
    require(len(launchers) == len(LAUNCHER_ACTIVITIES)
            and {activity.get(ANDROID + "name") for activity in launchers} == LAUNCHER_ACTIVITIES
            and all(
                activity.get(ANDROID + "label") == app.get(ANDROID + "label")
                and activity.get(ANDROID + "icon") and activity.get(ANDROID + "banner")
                for activity in launchers
            ), "Missing launcher activity, label or artwork")
    require(any(authority == f"{PACKAGE}.fileprovider" for authority in (
        provider.get(ANDROID + "authorities") for provider in app.findall("provider")
    )), "Missing edition-scoped FileProvider")
    require(all(item.get(ANDROID + "name") != "android.permission.REQUEST_INSTALL_PACKAGES"
                for item in manifest.findall("uses-permission")), "Found an installer permission")
    badging = run(tools / "aapt", "dump", "badging", apk)
    require("application-label:'NuvioTV Plus Multilaser'" in badging, "Unexpected launcher label")
    require(set(re.findall(r"(?m)^leanback-launchable-activity: name='([^']+)'", badging))
            == LAUNCHER_ACTIVITIES, "Missing or unexpected Android TV launcher activity")

    with ZipFile(apk) as package, ZipFile(baseline_apk) as baseline:
        provenance = [name for name in package.namelist() if name.endswith("version-control-info.textproto")]
        require(len(provenance) == 1 and sha.encode() in package.read(provenance[0]),
                "Embedded APK revision differs from the build revision")
        native = inventory(package)
        old = inventory(baseline)
        require({name.split("/")[1] for name in native} == ABIS, "APK is missing one or more ABIs")
        difference = sorted(path for path in (native.keys() | old.keys()) if native.get(path) != old.get(path))
        require(not difference, f"Native libraries differ from C07: {', '.join(difference)}")
        require({"assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm"} <= set(package.namelist()),
                "The APK is missing the packaged ART profiles")
        dex = b"".join(package.read(name) for name in package.namelist()
                      if re.fullmatch(r"classes\d*\.dex", name))
        for cls in (
            "androidx/media3/exoplayer/dash/DashMediaSource$Factory",
            "androidx/media3/exoplayer/hls/HlsMediaSource$Factory",
            "androidx/media3/exoplayer/rtsp/RtspMediaSource$Factory",
            "androidx/media3/exoplayer/smoothstreaming/SsMediaSource$Factory",
            "androidx/media3/datasource/OkHttpDataSource$Factory",
            "androidx/media3/datasource/DefaultDataSource",
        ):
            if cls == "androidx/media3/datasource/OkHttpDataSource$Factory":
                cls = "androidx/media3/datasource/okhttp/OkHttpDataSource$Factory"
            require(f"L{cls};".encode() in dex, f"Factory or data source missing from the APK: {cls}")
    if mapping is None:
        mapping_sha256, _ = release_mapping()
    else:
        with mapping.open("rb") as source:
            require(source.readline().startswith(b"# compiler: R8"), "Invalid R8 mapping from the build")
        mapping_sha256 = digest(mapping)
    return {
        "branch": BRANCH,
        "compiled_revision": sha,
        "c07_compiled_revision": BASELINE,
        "tag": TAG,
        "package": PACKAGE,
        "version_name": VERSION,
        "version_code": 1091,
        "min_sdk": 24,
        "target_sdk": 36,
        "debuggable": False,
        "abis": sorted(ABIS),
        "bytes": apk.stat().st_size,
        "sha256": digest(apk),
        "signing_certificate_sha256": certificate,
        "r8_mapping_sha256": mapping_sha256,
        "native_libraries_byte_identical_to_c07": len(native),
        "asset": NAME,
        "physical_tv_test": "pending",
    }


def existing_release():
    payload = run("gh", "api", "--paginate", f"repos/{REPOSITORY}/releases?per_page=100", "--jq",
                  f'.[] | select(.tag_name == "{TAG}")')
    require(payload.count("\n") == 0, "More than one release reports the candidate tag")
    return json.loads(payload) if payload else None


def tag_revision():
    tags = run("git", "ls-remote", "origin", f"refs/tags/{TAG}", f"refs/tags/{TAG}^{{}}")
    return tags.splitlines()[-1].split()[0] if tags else None


def matching_asset(release, receipt):
    assets = release["assets"]
    if not assets:
        return None
    require(len(assets) == 1, "The release contains more than one attachment")
    asset = assets[0]
    require(asset["name"] == NAME and asset["state"] == "uploaded"
            and asset["size"] == receipt["bytes"] and asset["digest"] == f"sha256:{receipt['sha256']}",
            "The release already contains an attachment with different bytes")
    return asset


def publish(apk, baseline_apk, tools, analyzer, mapping=None):
    sha = os.environ["GITHUB_SHA"]
    require(os.environ["GITHUB_REPOSITORY"] == REPOSITORY
            and os.environ["GITHUB_REF"] == f"refs/heads/{BRANCH}"
            and re.fullmatch(r"[0-9a-f]{40}", sha)
            and run("git", "rev-parse", "HEAD") == sha, "Unexpected publish context")
    receipt = inspect(apk, baseline_apk, tools, analyzer, sha, mapping)
    temp = Path(os.environ["RUNNER_TEMP"])
    staged = temp / NAME
    shutil.copyfile(apk, staged)
    require(digest(staged) == receipt["sha256"], "Staged APK no longer matches the verified file")

    release = existing_release()
    revision = tag_revision()
    require(revision in (None, sha), "The candidate tag already targets another revision")
    if release:
        require(release["prerelease"] and (revision == sha or release["target_commitish"] == sha),
                "The existing release differs from the expected candidate")
        require(release["draft"] or revision == sha, "The public release tag does not match the built revision")
        require(release["draft"] or matching_asset(release, receipt), "The public release has no verified APK")
    else:
        if revision is None:
            run("gh", "api", f"repos/{REPOSITORY}/git/refs", "-f", f"ref=refs/tags/{TAG}", "-f", f"sha={sha}")
        notes = temp / "multilaser-release-notes.md"
        notes.write_text(
            "Pré-release para validação física na Multilaser TL042.\n\n"
            f"- Revisão compilada `{sha}`\n"
            f"- SHA-256 do APK `{receipt['sha256']}`\n"
            f"- Certificado SHA-256 `{receipt['signing_certificate_sha256']}`\n\n"
            "Na primeira instalação, abra o APK na TV. Nas próximas versões, instale o novo APK "
            "por cima da Multilaser existente, sem desinstalar nem limpar os dados.\n",
            encoding="utf-8",
        )
        run("gh", "release", "create", TAG, "--verify-tag", "--target", sha, "--repo", REPOSITORY,
            "--title", TITLE, "--notes-file", notes, "--draft", "--prerelease", "--latest=false")
        release = existing_release()
        require(release is not None and release["draft"] and release["prerelease"], "Draft creation failed")

    if not matching_asset(release, receipt):
        run("gh", "release", "upload", TAG, staged, "--repo", REPOSITORY)
        release = existing_release()
        require(matching_asset(release, receipt), "GitHub did not receive the validated APK")
    require(tag_revision() == sha, "The candidate tag changed during publishing")
    if release["draft"]:
        run("gh", "release", "edit", TAG, "--repo", REPOSITORY, "--draft=false", "--prerelease", "--latest=false")
    release = existing_release()
    require(not release["draft"] and release["prerelease"] and tag_revision() == sha,
            "The published release changed state or revision")
    asset = matching_asset(release, receipt)
    require(asset is not None, "The published release has no APK")
    expected_url = f"https://github.com/{REPOSITORY}/releases/download/{TAG}/{NAME}"
    require(asset["browser_download_url"] == expected_url, "The APK has an unexpected download URL")
    staged.unlink()
    run("curl", "--fail", "--silent", "--show-error", "--retry", "3", "--location", expected_url, "--output", staged)
    require(digest(staged) == receipt["sha256"] and staged.stat().st_size == receipt["bytes"],
            "The downloaded APK differs from the validated binary")
    receipt.update(release_url=release["html_url"], download_url=expected_url)
    if workflow_run := os.environ.get("GITHUB_RUN_ID"):
        receipt["github_actions_run"] = workflow_run
    (temp / "multilaser-receipt.json").write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
    print(f"Published and verified {expected_url}")


def test_cases(path):
    for report in sorted(path.glob("TEST-*.xml")):
        yield from ET.parse(report).getroot().iter("testcase")


def verify_baseline(path):
    expected = {
        ("CloudflareDnsClockTest", "default session and resolver expire cached answers after elapsed time advances"),
        ("ManifestPrefixDashTest", "acceptsDashPreamblesWithSingleByteReads"),
    }
    observed = {}
    for case in test_cases(path):
        problem = case.find("failure")
        if problem is not None:
            observed[(case.get("classname").rsplit(".", 1)[-1], case.get("name"))] = problem.get("type")
    require(observed.keys() == expected and all(value.endswith("AssertionError") for value in observed.values()),
            f"Expected two C07 regression assertions and observed {observed}")
    print(f"C07 baseline reproduced {len(observed)} expected assertion failures.")


def report():
    for task in ("testFullDebugUnitTest", "testFullReleaseUnitTest"):
        cases = tuple(test_cases(Path("app/build/test-results") / task))
        if not cases:
            print(f"**{task}** — no completed XML reports.")
            continue
        failed = [case for case in cases if case.find("failure") is not None or case.find("error") is not None]
        skipped = [case for case in cases if case.find("skipped") is not None]
        print(f"**{task}** — {len(cases) - len(failed) - len(skipped)} passed, "
              f"{len(failed)} failed, {len(skipped)} skipped.")
        for case in failed + skipped:
            print(f"- {case.get('classname')}.{case.get('name')}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="action", required=True)
    baseline = commands.add_parser("baseline")
    baseline.add_argument("reports", type=Path)
    commands.add_parser("report")
    commands.add_parser("r8-report")
    for action in ("inspect", "publish"):
        release = commands.add_parser(action)
        for parameter in ("apk", "baseline_apk", "build_tools", "apkanalyzer"):
            release.add_argument(parameter, type=Path)
        release.add_argument("--mapping", type=Path)
    args = parser.parse_args()
    if args.action == "baseline":
        verify_baseline(args.reports)
    elif args.action == "report":
        report()
    elif args.action == "r8-report":
        mapping_sha256, mapping = release_mapping()
        print(f"{mapping_sha256}  {mapping}")
        resources = mapping.with_name("resources.txt")
        if resources.is_file() and resources.stat().st_size:
            print(f"{digest(resources)}  {resources}")
    elif args.action == "inspect":
        sha = run("git", "rev-parse", "HEAD")
        print(json.dumps(inspect(args.apk, args.baseline_apk, args.build_tools, args.apkanalyzer, sha, args.mapping), indent=2))
    else:
        publish(args.apk, args.baseline_apk, args.build_tools, args.apkanalyzer, args.mapping)
