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


def probe(command, timeout=15):
    try:
        return run(command, timeout), None
    except subprocess.TimeoutExpired:
        return None, "tempo_limite"
    except FileNotFoundError:
        return None, "ferramenta_indisponivel"
    except OSError:
        return None, "falha_execucao"


def signer_output(command):
    result, issue = probe(command, timeout=90)
    if issue:
        return None, issue
    diagnostic = result.stderr + "\n" + result.stdout
    if result.returncode and re.search(
        r"java_home|java.+(?:not found|not recognized)|could not find.+java|unsupportedclassversionerror|"
        r"unrecognized command|unknown command|unsupported command|unsupported option",
        diagnostic, re.IGNORECASE,
    ):
        return None, "ferramenta_indisponivel_ou_sem_suporte"
    return result, None


def signature_schemes(output):
    return select(r"^Verified using (v[0-9.]+) scheme [^:]+: (true|false)[ \t]*$", output)


def signing_history(signer, apk):
    lineage, issue = signer_output([signer, "lineage", "--in", str(apk), "--print-certs"])
    if issue:
        return {"status": issue}
    if not lineage.returncode:
        found = re.findall(
            r"^Signer #(\d+) in lineage certificate SHA-256 digest: ([0-9a-fA-F]{64})[ \t]*$",
            lineage.stdout, re.MULTILINE,
        )
        if found and [int(index) for index, _ in found] == list(range(1, len(found) + 1)):
            fingerprints = [fingerprint.lower() for _, fingerprint in found]
            return {"status": "encontrado", "certificados_sha256": fingerprints}
        return {"status": "formato_nao_reconhecido"}

    diagnostic = set((lineage.stderr + "\n" + lineage.stdout).splitlines())
    no_blocks = "The provided APK does not contain a valid V3 nor V3.1 signature block." in diagnostic
    no_lineage = "The provided APK does not contain a valid lineage." in diagnostic
    if not (no_blocks or no_lineage):
        return {"status": "falha_lineage"}

    # A missing lineage message alone also occurs with invalid blocks. Corroborate it with a
    # clean verification across the APK's supported API range, not just the TV's current API.
    whole, issue = signer_output([signer, "verify", "--verbose", str(apk)])
    if issue:
        return {"status": issue, "etapa": "confirmacao_ausencia"}
    if not whole.returncode and not whole.stderr.strip() and re.search(r"^Verifies$", whole.stdout, re.M):
        schemes = signature_schemes(whole.stdout)
        v3 = {schemes.get("v3"), schemes.get("v3.1")}
        if (no_blocks and v3 == {"false"}) or (no_lineage and "true" in v3 and None not in v3):
            return {"status": "ausente", "prova": "verificacao_integral_e_saida_explicita_do_apksigner"}
    return {"status": "falha_confirmacao_ausencia"}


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
            row = {"tipo": "base" if index == 0 else "split", "ordem": index + 1}
            result.append(row)
            if not re.fullmatch(r"/[A-Za-z0-9_./+=~-]+\.apk", remote) or ".." in PurePosixPath(remote).parts:
                row["status"] = "caminho_apk_nao_reconhecido"
                continue
            local = Path(folder) / f"{index}.apk"
            pull, issue = probe([*adb, "pull", remote, str(local)], timeout=240)
            if issue or pull.returncode or not local.is_file():
                row["status"] = issue or "copia_apk_indisponivel"
                continue
            try:
                row["sha256"] = read_hash(local)
            except OSError:
                row["status"] = "falha_leitura_copia"
                continue
            if signer is None:
                row["status"] = "apksigner_indisponivel"
                continue
            verified, issue = signer_output([signer, "verify", "--verbose", "--print-certs", "--min-sdk-version", str(api),
                                             "--max-sdk-version", str(api), str(local)])
            if issue or verified.returncode:
                row["status"] = issue or "assinatura_nao_verificada"
                continue
            certificates = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})[ \t]*$",
                                      verified.stdout, re.M)
            if not certificates:
                row["status"] = "certificado_atual_nao_reconhecido"
                continue
            row["status"] = "verificado_para_api_da_tv"
            row["certificados_sha256"] = [value.lower() for value in certificates]
            row["esquemas"] = signature_schemes(verified.stdout)
            row["lineage"] = signing_history(signer, local)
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
    if args.saida.exists() or args.saida.is_symlink():
        cli.error("o arquivo de saída já existe. Escolha um nome novo")
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._:\[\]%-]{0,199}", args.serial):
        cli.error("serial ADB inválido")
    adb = [args.adb, "-s", args.serial]
    state, issue = probe([*adb, "get-state"])
    if issue:
        cli.error(f"estado do dispositivo indisponível ({issue})")
    if state.returncode or state.stdout.strip() != "device":
        cli.error("o dispositivo escolhido precisa aparecer como device em adb devices -l")

    unavailable = {}

    def shell(label, *command):
        result, issue = probe([*adb, "shell", *command])
        if issue or result.returncode:
            unavailable[label] = issue or "comando_falhou"
            return ""
        return result.stdout.strip()

    raw_api = shell("api", "getprop", "ro.build.version.sdk")
    if not re.fullmatch(r"[1-9][0-9]{0,2}", raw_api):
        cli.error(f"nível de API indisponível ({unavailable.get('api', 'formato_nao_reconhecido')})")
    app = select(r"(?:^|\s)(versionCode|versionName|primaryCpuAbi|secondaryCpuAbi|targetSdk|minSdk)=([\w.+-]+)",
                 shell("versao_pacote", "dumpsys", "package", args.pacote))
    inventory = shell("caminhos_pacote", "pm", "path", args.pacote).splitlines()
    paths = [line.removeprefix("package:") for line in inventory if line.startswith("package:/")]
    bases = [path for path in paths if path.endswith("/base.apk")]
    if (not app.get("versionCode", "").isdigit() or not app.get("versionName") or app["versionName"] == "null"
            or not paths or len(paths) != len(inventory) or len(set(paths)) != len(paths)
            or (len(paths) > 1 and len(bases) != 1)):
        reason = unavailable.get("versao_pacote") or unavailable.get("caminhos_pacote") or "inventario_incompleto"
        cli.error(f"identidade do pacote indisponível ({reason})")
    paths.sort(key=lambda path: (path not in bases, path))
    firmware = {prop: raw_api if prop == "ro.build.version.sdk" else shell(prop, "getprop", prop) for prop in PROPERTIES}
    result = {
        "coletado_em": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "pacote": args.pacote, "firmware": firmware, "instalacao": app,
        "memoria_kib": select(r"^(MemTotal|MemAvailable):\s+(\d+)\s+kB", shell("memoria", "cat", "/proc/meminfo")),
        "resolucao_wm": [line for line in shell("resolucao", "wm", "size").splitlines()
                         if re.fullmatch(r"(?:Physical|Override) size: \d+x\d+", line)],
        "taxas_reportadas_hz": sorted(set(re.findall(
            r"(?:renderFrameRate|refreshRate|fps)=([0-9.]+)", shell("display", "dumpsys", "display")))),
    }
    storage = shell("armazenamento", "df", "-k", "/data").splitlines()
    if storage:
        fields = storage[-1].split()
        if len(fields) >= 6 and fields[1].isdigit() and fields[3].isdigit():
            result["armazenamento_data_kib"] = {"total": int(fields[1]), "disponivel": int(fields[3])}
    result["assinatura"] = "nao_solicitada"
    if args.certificado:
        result["assinatura"] = "pendente"
        try:
            result["apks"] = inspect_apks(adb, shutil.which(args.apksigner), int(raw_api), paths)
        except OSError:
            unavailable["copia_apks"] = "falha_temporario_local"
        else:
            if all(apk["status"] == "verificado_para_api_da_tv" for apk in result["apks"]):
                result["assinatura"] = "apks_verificados_individualmente"
    if args.desempenho:
        pid = shell("processo", "pidof", "-s", args.pacote)
        if pid.isdigit():
            mem = shell("memoria_processo", "dumpsys", "meminfo", pid)
            frames = shell("frames_processo", "dumpsys", "gfxinfo", args.pacote)
            executable = shell("bits_processo", "readlink", f"/proc/{pid}/exe")
            cpu = cpu_for_pid(shell("cpu_processo", "top", "-b", "-n", "1", "-p", pid), pid)
            result["instantaneo"] = {
                "meminfo_kib": select(r"^\s*(TOTAL PSS|TOTAL RSS|Java Heap|Native Heap|Graphics):\s*(\d+)", mem),
                "frames_ui_acumulados": select(r"^\s*(Total frames rendered|Janky frames|50th percentile):\s*([\d.]+)", frames),
                "bits_do_processo": executable[-2:] if executable.endswith(("app_process32", "app_process64")) else "indisponível",
                "cpu_percentual_instantaneo": cpu,
            }
        else:
            result["instantaneo"] = {"estado": "processo indisponível na consulta"}
    result["consultas_indisponiveis"] = unavailable
    result["coleta_parcial"] = bool(unavailable) or result["assinatura"] != "apks_verificados_individualmente" or any(
        apk.get("lineage", {}).get("status") not in (None, "encontrado", "ausente") for apk in result.get("apks", [])
    )
    with args.saida.open("x", encoding="utf-8") as stream:
        json.dump(result, stream, ensure_ascii=False, indent=2)
        stream.write("\n")
    print(f"Relatório de leitura salvo em {args.saida}")


if __name__ == "__main__":
    try:
        main()
    except (OSError, subprocess.TimeoutExpired) as failure:
        raise SystemExit(f"Coleta interrompida ({type(failure).__name__}). Confira as ferramentas, a TV e o destino.") from None
