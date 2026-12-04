#!/usr/bin/env python3
"""Contract tests for the collector with simulated ADB and apksigner."""

from contextlib import redirect_stderr, redirect_stdout
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch


script = Path(__file__).with_name("coletar-tcl.py")
spec = importlib.util.spec_from_file_location("coletor_tcl", script)
collector = importlib.util.module_from_spec(spec)
spec.loader.exec_module(collector)

CURRENT, PREVIOUS = "a" * 64, "b" * 64
SERIAL = "FIXTURE-PRIVATE-SERIAL"
BASE = "/data/app/PRIVATE_PACKAGE_PATH/base.apk"
SPLIT = "/data/app/PRIVATE_PACKAGE_PATH/split_config.arm64.apk"
NO_BLOCKS = "The provided APK does not contain a valid V3 nor V3.1 signature block."
VERIFIED = "Verifies\nVerified using v2 scheme (APK Signature Scheme v2): true\n"


class Fixture:
    def __init__(self):
        self.commands = []
        self.paths = [SPLIT, BASE]
        self.issues = {}
        self.identity = "versionCode=1083 minSdk=24 targetSdk=36\nversionName=1.2.0-beta.4\nprivateUserName=PRIVATE_ACCOUNT"
        self.lineage = (0, f"Signer #1 in lineage certificate SHA-256 digest: {PREVIOUS}\n"
                            f"Signer #2 in lineage certificate SHA-256 digest: {CURRENT}\n", "")
        self.whole = (0, VERIFIED + "Verified using v3 scheme (APK Signature Scheme v3): false\n"
                                   "Verified using v3.1 scheme (APK Signature Scheme v3.1): false\n", "")

    def __call__(self, command, timeout=15):
        self.commands.append(command)
        if command[0] == "fixture-adb":
            assert command[1:3] == ["-s", SERIAL]
            code, output, errors = self.adb(command[3:])
        elif command[0] == "fixture-signer":
            args = command[1:]
            issue = self.issues.get(("signer", args[0]))
            if issue:
                raise issue
            if args[0] == "lineage":
                assert args[1] == "--in" and args[3] == "--print-certs"
                code, output, errors = self.lineage
            elif args[:2] == ["verify", "--verbose"] and len(args) == 3:
                code, output, errors = self.whole
            else:
                assert args[:7] == ["verify", "--verbose", "--print-certs", "--min-sdk-version", "32", "--max-sdk-version", "32"]
                code, output, errors = 0, VERIFIED + f"Signer #1 certificate SHA-256 digest: {CURRENT}\n", ""
        else:
            raise AssertionError(command[0])
        return subprocess.CompletedProcess(command, code, output, errors)

    def adb(self, args):
        issue = self.issues.get(tuple(args))
        if issue:
            raise issue
        if args == ["get-state"]:
            return 0, "device\n", ""
        if args[0] == "pull":
            assert args[1] in (BASE, SPLIT)
            Path(args[2]).write_bytes(b"synthetic base" if args[1] == BASE else b"synthetic split")
            return 0, "", ""
        assert args[0] == "shell", args
        params = args[1:]
        if params[:1] == ["getprop"]:
            value = "32" if params[1] == "ro.build.version.sdk" else "fixture"
        elif params == ["dumpsys", "package", "com.nuviodebug.com"]:
            value = self.identity
        elif params == ["pm", "path", "com.nuviodebug.com"]:
            value = "\n".join("package:" + path for path in self.paths)
        elif params == ["pidof", "-s", "com.nuviodebug.com"]:
            value = "1234"
        elif params == ["dumpsys", "meminfo", "1234"]:
            value = "TOTAL PSS: 72315    TOTAL RSS: 125209"
        elif params == ["top", "-b", "-n", "1", "-p", "1234"]:
            value = "PID USER %CPU COMMAND\n1234 app 9.2 com.nuviodebug.com"
        else:
            assert params in (["wm", "size"], ["dumpsys", "display"], ["cat", "/proc/meminfo"],
                              ["df", "-k", "/data"], ["dumpsys", "gfxinfo", "com.nuviodebug.com"],
                              ["readlink", "/proc/1234/exe"]), params
            value = ""
        return 0, value, ""


class CollectorTest(unittest.TestCase):
    def collect(self, fake, signer="fixture-signer", serial=SERIAL, expect_error=False, create_output=False):
        with tempfile.TemporaryDirectory() as temp:
            out = Path(temp) / "identity.json"
            if create_output:
                out.write_text("preexisting")
            args = [str(script), "--serial", serial, "--pacote", "com.nuviodebug.com", "--saida", str(out),
                    "--adb", "fixture-adb", "--apksigner", "fixture-signer", "--certificado", "--desempenho"]
            with patch.object(collector, "run", fake), patch.object(collector.shutil, "which", return_value=signer), \
                    patch.object(sys, "argv", args), \
                    redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()) as error:
                if expect_error:
                    with self.assertRaises(SystemExit):
                        collector.main()
                    self.assertEqual(out.exists(), create_output)
                    if create_output:
                        self.assertEqual(out.read_text(), "preexisting")
                    return error.getvalue()
                collector.main()
            raw = out.read_text()
            for private in (BASE, SPLIT, SERIAL, "PRIVATE_ACCOUNT", "SECRET_DIAGNOSTIC", "PRIVATE_PACKAGE_PATH"):
                self.assertNotIn(private, raw)
            for command in fake.commands:
                if command[3:4] == ["pull"]:
                    self.assertFalse(Path(command[-1]).exists())
            return json.loads(raw)

    def test_real_lineage_output_two_certificates_and_multiple_apks(self):
        data = self.collect(Fixture())
        self.assertEqual(data["assinatura"], "apks_verificados_individualmente")
        self.assertEqual([(apk["tipo"], apk["ordem"]) for apk in data["apks"]], [("base", 1), ("split", 2)])
        self.assertNotEqual(data["apks"][0]["sha256"], data["apks"][1]["sha256"])
        for apk in data["apks"]:
            self.assertEqual(apk["certificados_sha256"], [CURRENT])
            self.assertEqual(apk["lineage"], {"status": "encontrado", "certificados_sha256": [PREVIOUS, CURRENT]})

    def test_absence_requires_full_verify_not_the_current_api_omit(self):
        fake = Fixture()
        fake.lineage = (1, "", NO_BLOCKS)
        data = self.collect(fake)
        self.assertEqual(data["apks"][0]["lineage"]["status"], "ausente")
        self.assertTrue(any(c[:3] == ["fixture-signer", "verify", "--verbose"] and len(c) == 4 for c in fake.commands))
        fake.whole = 1, "", "SECRET_DIAGNOSTIC"
        self.assertEqual(self.collect(fake)["apks"][0]["lineage"]["status"], "falha_confirmacao_ausencia")

    def test_unrecognized_successful_output_does_not_mean_no_rotation(self):
        fake = Fixture()
        fake.lineage = (0, f"Signer #1 certificate SHA-256 digest: {CURRENT}\n", "")
        data = self.collect(fake)
        self.assertEqual(data["apks"][0]["lineage"], {"status": "formato_nao_reconhecido"})
        self.assertTrue(data["coleta_parcial"])
        self.assertEqual(data["apks"][0]["certificados_sha256"], [CURRENT])

    def test_unsupported_unknown_and_failed_lineage_are_distinct(self):
        fake = Fixture()
        for message, status in [("Unrecognized command: lineage", "ferramenta_indisponivel_ou_sem_suporte"),
                                ("SECRET_DIAGNOSTIC", "falha_lineage")]:
            fake.lineage = (1, "", message)
            self.assertEqual(self.collect(fake)["apks"][0]["lineage"]["status"], status)

    def test_optional_timeouts_keep_verified_identity_and_certificate(self):
        fake = Fixture()
        for command in [("shell", "dumpsys", "display"), ("shell", "top", "-b", "-n", "1", "-p", "1234"),
                        ("signer", "lineage")]:
            fake.issues[command] = subprocess.TimeoutExpired("SECRET_DIAGNOSTIC", 1)
        data = self.collect(fake)
        self.assertEqual(data["instalacao"]["versionCode"], "1083")
        self.assertEqual(data["consultas_indisponiveis"], {"display": "tempo_limite", "cpu_processo": "tempo_limite"})
        self.assertEqual(data["apks"][0]["certificados_sha256"], [CURRENT])
        self.assertEqual(data["apks"][0]["lineage"]["status"], "tempo_limite")

    def test_missing_signer_and_one_failed_copy_leave_signature_pending(self):
        data = self.collect(Fixture(), signer=None)
        self.assertEqual(data["assinatura"], "pendente")
        self.assertTrue(data["coleta_parcial"])
        self.assertEqual(data["apks"][0]["status"], "apksigner_indisponivel")
        fake = Fixture()
        # Reject any attempted split path traversal and keep the valid base.
        fake.paths[0] = "/data/app/PRIVATE_PACKAGE_PATH/../unsigned.apk"
        data = self.collect(fake)
        self.assertEqual(data["assinatura"], "pendente")
        self.assertEqual(data["apks"][0]["status"], "verificado_para_api_da_tv")
        self.assertEqual(data["apks"][1]["status"], "caminho_apk_nao_reconhecido")

    def test_malformed_current_cert_is_pending(self):
        class UnrecognizedCertificate(Fixture):
            def __call__(self, command, timeout=15):
                if command[0] == "fixture-signer" and "--min-sdk-version" in command:
                    return subprocess.CompletedProcess(command, 0, VERIFIED, "")
                return super().__call__(command, timeout)

        data = self.collect(UnrecognizedCertificate())
        self.assertEqual(data["assinatura"], "pendente")
        self.assertEqual(data["apks"][0]["status"], "certificado_atual_nao_reconhecido")

    def test_required_device_api_or_package_failures_produce_no_identity(self):
        for command in [("get-state",), ("shell", "getprop", "ro.build.version.sdk"), ("shell", "pm", "path", "com.nuviodebug.com")]:
            fake = Fixture()
            fake.issues[command] = subprocess.TimeoutExpired("SECRET_DIAGNOSTIC", 1)
            self.assertNotIn("SECRET_DIAGNOSTIC", self.collect(fake, expect_error=True))
        fake = Fixture()
        fake.identity = "primaryCpuAbi=arm64-v8a"
        self.assertIn("inventario_incompleto", self.collect(fake, expect_error=True))

    def test_refuses_overwrite_and_invalid_serial_before_using_adb(self):
        fake = Fixture()
        self.collect(fake, expect_error=True, create_output=True)
        self.collect(fake, expect_error=True, serial="-injected")
        self.assertEqual(fake.commands, [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
