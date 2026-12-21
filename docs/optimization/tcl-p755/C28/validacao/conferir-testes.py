"""Confere os artefatos extraídos do build e das migrações C27 → C28."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
from xml.etree import ElementTree as ET

CONTROL = "b0943a8edb836b53f328e9374063fb41e36d2734"
RELEASE = "d974cacde72e384437e1ef0e931bf76bc150441a"
MIGRATION = "5941791afb32dc7407564cf517efc271b2f4b39a"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def read_suite(file):
    root = ET.parse(file).getroot()
    counts = {field: sum(int(s.get(field, 0)) for s in root.findall("testsuite"))
              for field in ("tests", "failures", "errors", "skipped")}
    cases = root.findall(".//testcase")
    skipped = [c.get("classname") + "." + c.get("name") for c in cases if c.find("skipped") is not None]
    require(counts["tests"] == len(cases) and len(cases) > 0, file.name)
    require(not counts["failures"] and not counts["errors"] and len(skipped) == counts["skipped"], file.name)
    names = sorted(c.get("name") for c in cases if c.get("classname").endswith((".C28LogTest", ".C28IncidentTest"))
                   and c.find("skipped") is None)
    require(len(set(names)) == len(names) == 7, "C28 " + file.name)
    return dict(**counts, passed=len(cases)-len(skipped), ignored=skipped, C28=names,
                xml_sha256=sha256(file.read_bytes()).hexdigest())


def migration(folder, policy, enabled):
    lab = folder / f"tcl-upgrade-{policy}-{enabled}"
    phases = {}
    require((lab / "android-sdk.txt").read_text().strip() == "36", lab)
    require((lab / "abis.txt").read_text().split(",")[0].strip() == "x86_64", lab)
    for step in ("seed", "update", "reopen", "restart"):
        path = lab / "upgrade" / f"{enabled}-{step}"
        revision, code = (CONTROL, 1112) if step == "seed" else (MIGRATION, 1113)
        require((path / "revision.txt").read_text().strip() == revision, path)
        observation = (path / "observations.txt").read_text()
        require("OK (1 test)" in (path / "instrument.txt").read_text(), path)
        require(f"upgrade={step} schema=2 code={code} persisted={enabled} actual={enabled} count=10 bytes=11000" in observation, path)
        require(f"migration profiles=3 shared=1 recent=3 favorites=3 resume=3 http={policy} isolated=3 dns={enabled} permissions=ok buffer=3 controls=3 journal=3" in observation, path)
        app, = re.findall(r"^com\.nuviodebug\.com ([a-f0-9]{64})$", (path / "installation.txt").read_text(), re.M)
        phases[step] = app
    require(len(set(phases.values())) == 2 and phases["update"] == phases["reopen"] == phases["restart"], lab)
    return dict(policy=policy, enabled=enabled=="true", phases=list(phases), control_debug=phases["seed"],
                candidate_debug=phases["update"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifacts", type=Path)
    args = parser.parse_args()
    suites = {task: read_suite(args.artifacts / "jvm" / f"{task}.xml")
              for task in ("testFullDebugUnitTest", "testFullReleaseUnitTest")}
    require(suites["testFullReleaseUnitTest"]["C28"] == suites["testFullDebugUnitTest"]["C28"], "C28")
    require(suites["testFullReleaseUnitTest"]["skipped"] == 0 and suites["testFullDebugUnitTest"]["skipped"] == 1, "Omissões")
    scenarios = [migration(args.artifacts / "migrations", policy, enabled)
                 for policy in ("BLOCK", "ASK", "ALLOW") for enabled in ("false", "true")]
    result = dict(revision=RELEASE, control=CONTROL, build_run=50885395788, migration_revision=MIGRATION,
                  migration_run=50887620763, migration_fixture_compilation_failure=50885438602,
                  github_jvm=suites, migration_full_debug_x86_64=scenarios, physical_c28=False)
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
