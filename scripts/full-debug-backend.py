#!/usr/bin/env python3
"""Install and verify the public NuvioTV login configuration for debug APKs."""

import argparse
import hashlib
from pathlib import Path
import re
from zipfile import ZipFile


BACKEND_URL = b"https://api.nuvio.tv"
# Public ratings origins in the same pinned official APK. No auth keys are copied.
RATINGS_URLS = {
    b"IMDB_TAPFRAME_API_BASE_URL": b"https://imdb.tapframe.space",
    b"IMDB_RATINGS_API_BASE_URL": b"https://seriesgraph.com",
}
# NuvioMedia/NuvioTV release 1.2.0-beta.4, arm64 full APK. Only the known
# Supabase anon key is copied. All other values from the APK are ignored.
PUBLIC_KEY_DIGEST = "6b7befdd81520f4641f8043f67ebbe26a4cdf81a5374b4da3781cf533c74f43a"
EXPECTED_ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}
JWT_PATTERN = re.compile(rb"eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+")


def dex_files(package):
    return (
        package.read(name)
        for name in package.namelist()
        if re.fullmatch(r"classes\d*\.dex", name)
    )


def public_client_key(apk):
    with ZipFile(apk) as package:
        for dex in dex_files(package):
            for token in JWT_PATTERN.findall(dex):
                if hashlib.sha256(token).hexdigest() == PUBLIC_KEY_DIGEST:
                    return token
    raise SystemExit("The verified public NuvioTV anon key was absent from the upstream APK.")


def has_endpoint(dex, url):
    return any(url + b"\0" in data or url + b"/\0" in data for data in dex)


def prepare(upstream, properties):
    key = public_client_key(upstream)
    with ZipFile(upstream) as package:
        dex = list(dex_files(package))
    if not all(has_endpoint(dex, url) for url in RATINGS_URLS.values()):
        raise SystemExit("The pinned official APK is missing the expected public ratings URLs.")
    entries = {b"NUVIO_SUPABASE_URL": BACKEND_URL, b"NUVIO_SUPABASE_ANON_KEY": key, **RATINGS_URLS}
    properties.write_bytes(b"".join(name + b"=" + value + b"\n" for name, value in entries.items()))


def verify(upstream, apk, expected_abis=EXPECTED_ABIS):
    key = public_client_key(upstream)
    with ZipFile(apk) as package:
        names = package.namelist()
        abis = {name.split("/")[1] for name in names if name.startswith("lib/") and name.endswith(".so")}
        dex = list(dex_files(package))

    if "AndroidManifest.xml" not in names or abis != expected_abis:
        raise SystemExit(f"Unexpected APK manifest or ABI set: {sorted(abis)}; expected {sorted(expected_abis)}")
    if not any(BACKEND_URL + b"\0" in data for data in dex) or not any(key + b"\0" in data for data in dex):
        raise SystemExit("The APK is missing the expected public NuvioTV login configuration.")
    if not all(has_endpoint(dex, url) for url in RATINGS_URLS.values()):
        raise SystemExit("The APK is missing the expected public episode ratings URLs.")
    print(f"{apk.name}: {', '.join(sorted(abis))}")
    print("Verified the public NuvioTV login and episode ratings URLs in the APK.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("prepare", "verify"))
    parser.add_argument("upstream_apk", type=Path)
    parser.add_argument("target", type=Path)
    parser.add_argument("--abi", choices=sorted(EXPECTED_ABIS), help="Require this single ABI when verifying.")
    args = parser.parse_args()
    if args.command == "verify":
        verify(args.upstream_apk, args.target, {args.abi} if args.abi else EXPECTED_ABIS)
    else:
        prepare(args.upstream_apk, args.target)
