#!/usr/bin/env python3
"""Check the native package distributed to the TCL P755."""

import sys
from zipfile import ZipFile


def verify_arm32(apk):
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
            len(item.filename.split("/")) != 3 or item.filename.split("/")[1] != "armeabi-v7a"
            for item in libraries
        ):
            raise ValueError("TCL FullRelease must have only lib/armeabi-v7a/")
        if len({item.filename for item in libraries}) != len(libraries):
            raise ValueError("TCL APK contains duplicate native paths")
        missing = required.difference(item.filename.rsplit("/", 1)[-1] for item in libraries if item.file_size > 0)
        if missing:
            raise ValueError(f"Missing TCL ARM32 libraries: {', '.join(sorted(missing))}")
        for item in libraries:
            with archive.open(item) as library:
                header = library.read(20)
                if header[:6] != b"\x7fELF\x01\x01" or header[18:20] != b"\x28\x00":
                    raise ValueError(f"Expected a little-endian ELF32 ARM binary: {item.filename}")
    print(f"TCL armeabi-v7a verified ({len(libraries)} ELF32 ARM binaries).")


if __name__ == "__main__":
    verify_arm32(sys.argv[1])
