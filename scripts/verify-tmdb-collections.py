#!/usr/bin/env python3
"""Smoke-test the TMDB collection configuration shipped in the fork's test APK."""

import argparse
import json
from pathlib import Path
import re
import subprocess
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import urlopen
from zipfile import ZipFile


def read_client_key(apkanalyzer, apk):
    code = subprocess.check_output(
        [apkanalyzer, "dex", "code", "--class", "com.nuvio.tv.BuildConfig", apk], text=True
    )
    match = re.search(r'^\.field .*? TMDB_API_KEY:Ljava/lang/String; = "([0-9a-fA-F]{32})"$', code, re.M)
    if not match:
        raise SystemExit(
            "FullDebug is missing a TMDB v3 client key. Set the Actions repository secret "
            "TMDB_PUBLIC_CLIENT_KEY to a fork-owned key approved for distribution in the app."
        )
    return match[1]


def read_optimized_client_key(apk, approved_input):
    key = approved_input.read_bytes().strip()
    if not re.fullmatch(rb"[0-9a-fA-F]{32}", key):
        raise SystemExit("The approved TMDB client input must be a single 32-character v3 key.")
    # R8 may inline BuildConfig constants. An ASCII DEX string is prefixed by
    # its ULEB128 UTF-16 length and terminated by a zero byte.
    literal = bytes((len(key),)) + key + b"\0"
    with ZipFile(apk) as package:
        for name in package.namelist():
            if re.fullmatch(r"classes\d*\.dex", name) and literal in package.read(name):
                return key.decode("ascii")
    raise SystemExit("The approved public TMDB client key was absent from the optimized APK.")


def get_json(path, key, **params):
    query = urlencode({"api_key": key, "language": "pt-BR", **params})
    try:
        with urlopen(f"https://api.themoviedb.org/3/{path}?{query}", timeout=20) as response:
            return json.load(response)
    except HTTPError as error:
        raise SystemExit(f"TMDB {path} returned HTTP {error.code}.") from None
    except (URLError, TimeoutError, ValueError):
        raise SystemExit(f"TMDB {path} could not return a JSON response.") from None


def verify_collections(key):
    for media_type in ("movie", "tv"):
        path = f"discover/{media_type}"
        for filters in ({}, {"watch_region": "BR", "with_watch_providers": "8"}):
            results = get_json(path, key, **filters).get("results") or []
            title_field = "title" if media_type == "movie" else "name"
            if not any(item.get("id") and item.get(title_field) for item in results):
                raise SystemExit(f"TMDB {path} returned no selectable titles.")
        print(f"Verified {path} and provider-filtered titles in BR.")
    for path in ("movie/550/external_ids", "tv/1399/external_ids"):
        if not re.fullmatch(r"tt\d+", get_json(path, key).get("imdb_id") or ""):
            raise SystemExit(f"TMDB {path} did not supply an IMDb ID for source lookup.")
        print(f"Verified {path} for source lookup.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apkanalyzer", type=Path)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--approved-client-key-file", type=Path,
                        help="Compare the approved public key against an optimized APK's DEX.")
    args = parser.parse_args()
    if args.approved_client_key_file:
        key = read_optimized_client_key(args.apk, args.approved_client_key_file)
    else:
        key = read_client_key(args.apkanalyzer, args.apk)
    verify_collections(key)
