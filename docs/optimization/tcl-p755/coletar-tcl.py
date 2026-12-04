#!/usr/bin/env python3
"""Coleta de leitura por dispositivo e pacote. Requer Python 3.9 ou superior."""

import argparse
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import tempfile


PROPERTIES = (
    "ro.product.manufacturer", "ro.product.model", "ro.product.device",
    "ro.build.version.release", "ro.build.version.sdk", "ro.build.version.security_patch",
    "ro.build.display.id", "ro.product.cpu.abilist", "ro.config.low_ram",
    "dalvik.vm.heapgrowthlimit", "dalvik.vm.heapsize",
)


def run(command, timeout=15):
    return subprocess.run(command, text=True, encoding="utf-8", errors="replace", capture_output=True,
                          timeout=timeout, check=False)


def read_hash(path):
    checksum = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            checksum.update(block)
    return checksum.hexdigest()


def select(pattern, content):
    return dict(re.findall(pattern, content, flags=re.MULTILINE))


def cpu_for_pid(content, pid):
    columns = None
    for line in content.splitlines():
        fields = line.split()
        if "PID" in fields and "%CPU" in fields:
            columns = (fields.index("PID"), fields.index("%CPU"))
        elif columns and len(fields) > max(columns) and fields[columns[0]] == pid:
            if re.fullmatch(r"\d+(?:\.\d+)?", fields[columns[1]]):
                return float(fields[columns[1]])
    return None


def inspect_apks(adb, signer, api, paths):
    result = []
    with tempfile.TemporaryDirectory(prefix="tcl-p755-identidade-") as folder:
        for index, remote in enumerate(paths):
            name = PurePosixPath(remote).name
            if not re.fullmatch(r"/[A-Za-z0-9_./+=~-]+\.apk", remote):
                result.append({"status": "caminho APK inesperado"})
                continue
            local = Path(folder) / f"{index}.apk"
            pull = run([*adb, "pull", remote, str(local)], timeout=240)
            row = {"arquivo": name, "tipo": "base" if index == 0 else "split"}
            result.append(row)
            if pull.returncode or not local.is_file():
                row["status"] = "cópia indisponível nesta instalação"
                continue
            row["sha256"] = read_hash(local)
            if signer is None:
                row["status"] = "apksigner indisponível"
                continue
            verified = run([signer, "verify", "--verbose", "--print-certs", "--min-sdk-version", str(api),
                            "--max-sdk-version", str(api), str(local)], timeout=90)
            row["status"] = "verificado para a API da TV" if not verified.returncode else "assinatura não verificada"
            if not verified.returncode:
                row["certificados_sha256"] = re.findall(
                    r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", verified.stdout, re.M)
                row["esquemas"] = select(r"^Verified using (v[0-9.]+) scheme [^:]+: (true|false)\s*$", verified.stdout)
                lineage = run([signer, "lineage", "--in", str(local), "--print-certs"], timeout=60)
                if not lineage.returncode:
                    row["lineage_sha256"] = re.findall(
                        r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", lineage.stdout, re.M)
    return result


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--serial", required=True, help="Primeira coluna do aparelho em adb devices -l")
    cli.add_argument("--pacote", required=True, choices=("com.nuvio.tv", "com.nuviodebug.com", "com.nuvio.tv.debug"))
    cli.add_argument("--saida", required=True, type=Path)
    cli.add_argument("--adb", default="adb")
    cli.add_argument("--apksigner", default="apksigner")
    cli.add_argument("--certificado", action="store_true", help="Copiar temporariamente os APKs para verificar assinatura")
    cli.add_argument("--desempenho", action="store_true", help="Ler métricas instantâneas do processo, se estiver aberto")
    args = cli.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._:\[\]%-]{0,199}", args.serial):
        cli.error("serial ADB inválido")
    adb = [args.adb, "-s", args.serial]
    if run([*adb, "get-state"]).stdout.strip() != "device":
        cli.error("o dispositivo escolhido precisa aparecer como device em adb devices -l")

    def shell(*command):
        result = run([*adb, "shell", *command])
        return result.stdout.strip() if not result.returncode else ""

    firmware = {prop: shell("getprop", prop) for prop in PROPERTIES}
    raw_api = firmware["ro.build.version.sdk"]
    if not re.fullmatch(r"[1-9][0-9]{0,2}", raw_api):
        cli.error("nível de API indisponível")
    app = select(r"(?:^|\s)(versionCode|versionName|primaryCpuAbi|secondaryCpuAbi|targetSdk|minSdk)=([\w.+-]+)",
                 shell("dumpsys", "package", args.pacote))
    paths = re.findall(r"^package:(/[^\r\n]+)$", shell("pm", "path", args.pacote), re.M)
    if not app or not paths:
        cli.error("pacote não encontrado para o usuário atual da TV")
    paths.sort(key=lambda path: (not path.endswith("/base.apk"), path))
    result = {
        "coletado_em": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "pacote": args.pacote, "firmware": firmware, "instalacao": app,
        "memoria_kib": select(r"^(MemTotal|MemAvailable):\s+(\d+)\s+kB", shell("cat", "/proc/meminfo")),
        "resolucao_wm": [line for line in shell("wm", "size").splitlines()
                         if re.fullmatch(r"(?:Physical|Override) size: \d+x\d+", line)],
        "taxas_reportadas_hz": sorted(set(re.findall(
            r"(?:renderFrameRate|refreshRate|fps)=([0-9.]+)", shell("dumpsys", "display")))),
    }
    storage = shell("df", "-k", "/data").splitlines()
    if storage:
        fields = storage[-1].split()
        if len(fields) >= 6 and fields[1].isdigit() and fields[3].isdigit():
            result["armazenamento_data_kib"] = {"total": int(fields[1]), "disponivel": int(fields[3])}
    if args.certificado:
        result["apks"] = inspect_apks(adb, shutil.which(args.apksigner), int(raw_api), paths)
    if args.desempenho:
        pid = shell("pidof", "-s", args.pacote)
        if pid.isdigit():
            mem = shell("dumpsys", "meminfo", pid)
            frames = shell("dumpsys", "gfxinfo", args.pacote)
            executable = shell("readlink", f"/proc/{pid}/exe")
            cpu = cpu_for_pid(shell("top", "-b", "-n", "1", "-p", pid), pid)
            result["instantaneo"] = {
                "meminfo_kib": select(r"^\s*(TOTAL PSS|TOTAL RSS|Java Heap|Native Heap|Graphics):\s*(\d+)", mem),
                "frames_ui_acumulados": select(r"^\s*(Total frames rendered|Janky frames|50th percentile):\s*([\d.]+)", frames),
                "bits_do_processo": executable[-2:] if executable.endswith(("app_process32", "app_process64")) else "indisponível",
                "cpu_percentual_instantaneo": cpu,
            }
        else:
            result["instantaneo"] = {"estado": "processo não está aberto"}
    with args.saida.open("x", encoding="utf-8") as stream:
        json.dump(result, stream, ensure_ascii=False, indent=2)
        stream.write("\n")
    print(f"Relatório de leitura salvo em {args.saida}")


if __name__ == "__main__":
    try:
        main()
    except (OSError, subprocess.TimeoutExpired) as failure:
        raise SystemExit(f"Coleta interrompida ({type(failure).__name__}). Confira as ferramentas, a TV e o destino.") from None
