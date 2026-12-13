#!/usr/bin/env python3
"""Check the native package distributed to the TCL P755."""

import argparse
from zipfile import ZipFile


ELF = {
    "armeabi-v7a": (1, 40),
    "arm64-v8a": (2, 183),
}


def verify_abi(apk, abi):
    elf_class, machine = ELF[abi]
    required = {
        "libasskt.so",
        "libffmpegJNI.so",
        "libgav1JNI.so",
        "libmedia3_exoplayer_jni.so",
        "libnuvio_engine.so",
        "libnuvio_usenet.so",
    }
    with ZipFile(apk) as archive:
        libraries = [item for item in archive.infolist()
                     if not item.is_dir() and item.filename.startswith("lib/")]
        if not libraries or any(
            len(item.filename.split("/")) != 3 or item.filename.split("/")[1] != abi
            for item in libraries
        ):
            raise ValueError(f"TCL FullRelease must have only lib/{abi}/")
        if len({item.filename for item in libraries}) != len(libraries):
            raise ValueError("TCL APK contains duplicate native paths")
        missing = required.difference(item.filename.rsplit("/", 1)[-1] for item in libraries if item.file_size > 0)
        if missing:
            raise ValueError(f"Missing TCL {abi} libraries: {', '.join(sorted(missing))}")
        for item in libraries:
            with archive.open(item) as library:
                header = library.read(20)
                if header[:6] != b"\x7fELF" + bytes((elf_class, 1)) or int.from_bytes(header[18:20], "little") != machine:
                    raise ValueError(f"Expected a little-endian {abi} ELF binary: {item.filename}")
    print(f"TCL {abi} verified ({len(libraries)} native libraries).")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk")
    parser.add_argument("abi", choices=ELF)
    args = parser.parse_args()
    verify_abi(args.apk, args.abi)
