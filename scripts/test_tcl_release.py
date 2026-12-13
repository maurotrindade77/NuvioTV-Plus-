"""Offline tests for the TCL release ABI and draft publication checks."""

import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch
from zipfile import ZipFile

from verify_tcl_abi import ELF, verify_abi

SPEC = importlib.util.spec_from_file_location("upload", Path(__file__).with_name("upload-tcl-candidate.py"))
upload = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(upload)

LIBRARIES = ("libasskt.so", "libffmpegJNI.so", "libgav1JNI.so", "libmedia3_exoplayer_jni.so",
             "libnuvio_engine.so", "libnuvio_usenet.so")


def native_library(abi):
    elf_class, machine = ELF[abi]
    return b"\x7fELF" + bytes((elf_class, 1)) + bytes(12) + machine.to_bytes(2, "little")


class ReleaseChecks(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.work = Path(directory.name)

    def apk(self, abi, binary_abi=None, extra_abi=None):
        path = self.work / "fixture.apk"
        with ZipFile(path, "w") as apk:
            for name in LIBRARIES:
                apk.writestr(f"lib/{abi}/{name}", native_library(binary_abi or abi))
            if extra_abi:
                apk.writestr(f"lib/{extra_abi}/other.so", native_library(extra_abi))
        return path

    def test_both_single_abi_apks(self):
        for abi in ELF:
            verify_abi(self.apk(abi), abi)

    def test_wrong_elf_and_mixed_apk(self):
        with self.assertRaisesRegex(ValueError, "ELF binary"):
            verify_abi(self.apk("arm64-v8a", binary_abi="armeabi-v7a"), "arm64-v8a")
        with self.assertRaisesRegex(ValueError, "only lib/"):
            verify_abi(self.apk("armeabi-v7a", extra_abi="arm64-v8a"), "armeabi-v7a")

    def draft(self):
        arm32 = "NuvioTV-Plus-TCL-P755-Candidato-18.apk"
        arm64 = "NuvioTV-Plus-TCL-P755-Candidato-18-ARM64.apk"
        manifest = dict(tag="tcl-p755-candidato-18", build_sha="a"*40, signing_run=42,
                        asset=arm32, sha256="b"*64, size=100, publish=True,
                        arm64=dict(asset=arm64, sha256="c"*64, size=200))
        release = dict(draft=True, prerelease=True, body="TCL_VERSION_CODE=1103", assets=[])
        return manifest, release

    @staticmethod
    def github_asset(asset):
        return dict(name=asset["asset"], state="uploaded", size=asset["size"],
                    digest="sha256:" + asset["sha256"])

    def test_validate_both_before_upload_and_publish(self):
        manifest, draft = self.draft()
        complete = dict(draft, assets=[self.github_asset(asset) for asset in (manifest, manifest["arm64"])])
        draft["assets"] = complete["assets"][:1]  # Retry after a previous interrupted upload.
        with (patch.object(upload, "download_signed_artifact") as download,
              patch.object(upload, "verify_signed_apk") as verify,
              patch.object(upload, "release_metadata", side_effect=[complete, dict(complete, draft=False)]),
              patch.object(upload.subprocess, "check_output", return_value=manifest["build_sha"]),
              patch.object(upload.subprocess, "run") as gh_run):
            events = Mock()
            events.attach_mock(download, "download")
            events.attach_mock(verify, "verify")
            events.attach_mock(gh_run, "run")
            upload.attach_current_candidate("owner/project", manifest, 1, draft, "18")
        self.assertEqual([c[0] for c in events.mock_calls], ["download", "verify", "verify", "run", "run"])
        self.assertEqual(gh_run.call_args_list[0].args[0][:4], ["gh", "release", "upload", manifest["tag"]])
        self.assertTrue(gh_run.call_args_list[0].args[0][4].endswith(manifest["arm64"]["asset"]))
        self.assertIn("--draft=false", gh_run.call_args_list[1].args[0])

    def test_arm64_failure_leaves_draft_untouched(self):
        manifest, draft = self.draft()
        with (patch.object(upload, "download_signed_artifact"),
              patch.object(upload, "verify_signed_apk", side_effect=[None, ValueError("ARM64 failed")]),
              patch.object(upload.subprocess, "check_output", return_value=manifest["build_sha"]),
              patch.object(upload.subprocess, "run") as gh_run):
            with self.assertRaisesRegex(ValueError, "ARM64 failed"):
                upload.attach_current_candidate("owner/project", manifest, 1, draft, "18")
            gh_run.assert_not_called()

    def test_missing_arm64_does_not_promote_paired_draft(self):
        manifest, draft = self.draft()
        incomplete = dict(draft, assets=[self.github_asset(manifest)])
        with (patch.object(upload, "download_signed_artifact"),
              patch.object(upload, "verify_signed_apk"),
              patch.object(upload, "release_metadata", return_value=incomplete),
              patch.object(upload.subprocess, "check_output", return_value=manifest["build_sha"]),
              patch.object(upload.subprocess, "run") as gh_run):
            with self.assertRaisesRegex(ValueError, "complete verified set"):
                upload.attach_current_candidate("owner/project", manifest, 1, draft, "18")
            self.assertTrue(all(call.args[0][2] == "upload" for call in gh_run.call_args_list))


if __name__ == "__main__":
    unittest.main()
