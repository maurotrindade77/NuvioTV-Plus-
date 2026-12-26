"""Confere os artefatos extraídos do build e das migrações C36 → C37."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
from xml.etree import ElementTree as ET

CONTROL = "e83b2ca55729b12136fc481686995fc6bca2b6ef"
RELEASE = "ceaf900788c90564e65680aa4271ff47bb003069"
MIGRATION = "ceaf900788c90564e65680aa4271ff47bb003069"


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
    legacy = [c for c in cases if c.get("classname").endswith(".C31PlaybackTest") and not len(c)]
    require(len(legacy) == 12, "C31 " + file.name)
    require(all(not any(tag in ["failure", "error"] for tag in (x.tag for x in c)) for c in cases), "XML")
    names = sorted(c.get("name") for c in cases if c.get("classname").endswith((".C32PlaybackTest", ".C32HandoffTest", ".C32IntroTest", ".C32NextEpisodeTest", ".C32OrderTest"))
                   and c.find("skipped") is None)
    require(len(set(names)) == len(names) == 17, "C32 " + file.name)
    new = sorted(c.get("classname").split(".")[-1]+"."+c.get("name") for c in cases
                 if c.get("classname").split(".")[-1].startswith("C33") and not len(c))
    require(len(new)==len(set(new))==21, "C33 " + file.name)
    current = sorted(c.get("name") for c in cases if c.get("classname").endswith(".C34PlaybackTest")
                     and c.find("skipped") is None)
    require(len(current)==len(set(current))==15, "C34 "+file.name)
    added = sorted(c.get("name") for c in cases if c.get("classname").endswith(".C35PlaybackTest")
                   and not len(c))
    require(len(added)==len(set(added))==13, "C35 "+file.name)
    episodes = sorted(c.get("name") for c in cases if c.get("classname").endswith(".C36PlaybackTest")
                     and not len(c))
    require(len(episodes)==len(set(episodes))==9, "C36 "+file.name)
    classes = {"NavigationOrderTest": 3, "ProfileDiagnosticsResetTest": 1, "ProfileCacheTest": 1,
               "WatchRefreshSchedulerTest": 4, "TrackingSourcesTest": 10,
               "TrackingSourcePendingMarksTest": 1, "TrackingSourceMemoryTest": 3}
    features = {}
    for group, expected in classes.items():
        methods = sorted(c.get("name") for c in cases if c.get("classname").endswith("."+group) and not len(c))
        require(len(methods) == len(set(methods)) == expected, group + " " + file.name)
        features[group] = methods
    return dict(C37=features,C36=episodes,C35=added,C34=current,C33=new, **counts, passed=len(cases)-len(skipped), ignored=skipped, C32=names,
                xml_sha256=sha256(file.read_bytes()).hexdigest())


def migration(folder, policy, enabled):
    lab = folder / f"tcl-upgrade-{policy}-{enabled}"
    phases = {}
    require((lab / "android-sdk.txt").read_text().strip() == "36", lab)
    require((lab / "abis.txt").read_text().split(",")[0].strip() == "x86_64", lab)
    for step in ("seed", "update", "reopen", "restart"):
        path = lab / "upgrade" / f"{enabled}-{step}"
        revision, code = (CONTROL, 1121) if step == "seed" else (MIGRATION, 1122)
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


def android_tv(folder):
    require((folder/"tree.txt").read_text().strip()=="8cf31c8caf02f4f8d66c01afe70ecb8ef4cec2de", "Árvore")
    require((folder/"android-sdk.txt").read_text().strip()=="36", "API")
    require((folder/"abis.txt").read_text().split(",")[0].strip()=="x86_64", "ABI")
    results={}
    for path in sorted(folder.rglob("TEST-*.xml")):
        suite=ET.parse(path).getroot()
        tests=suite.findall(".//testcase")
        require(len(tests)==int(suite.get("tests")) and len(tests)>0, path.name)
        require(all(int(suite.get(k))==0 for k in ("errors", "failures", "skipped")), path.name)
        require(not any(t.find("skipped") is not None or t.find("failure") is not None or
                        t.find("error") is not None for t in tests), path.name)
        results[path.parent.name]=dict(passed=len(tests),xml_sha256=sha256(path.read_bytes()).hexdigest())
        if path.parent.name == "suite":
            focus = sorted(t.get("name") for t in tests
                           if t.get("classname").endswith(".SourceNavigationDuringSearchTest"))
            require(focus == ["inPlayer", "initial", "nextEpisode"], "Navegação durante a busca")
            results["suite"]["during_search"] = focus
    require(len(results)==6 and results["suite"]["passed"]==87, "Android TV")
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifacts", type=Path)
    args = parser.parse_args()
    suites = {task: read_suite(args.artifacts / "jvm" / f"{task}.xml")
              for task in ("testFullDebugUnitTest", "testFullReleaseUnitTest")}
    require(suites["testFullReleaseUnitTest"]["C32"] == suites["testFullDebugUnitTest"]["C32"], "C32")
    require(suites["testFullReleaseUnitTest"]["skipped"] == 0 and suites["testFullDebugUnitTest"]["skipped"] == 1, "Omissões")
    require(suites["testFullReleaseUnitTest"]["C34"] == suites["testFullDebugUnitTest"]["C34"], "C34")
    require(suites["testFullReleaseUnitTest"]["C33"] == suites["testFullDebugUnitTest"]["C33"], "C33")
    require(suites["testFullReleaseUnitTest"]["C35"] == suites["testFullDebugUnitTest"]["C35"], "C35")
    require(suites["testFullReleaseUnitTest"]["C36"] == suites["testFullDebugUnitTest"]["C36"], "C36")
    require(suites["testFullReleaseUnitTest"]["C37"] == suites["testFullDebugUnitTest"]["C37"], "C37")
    scenarios = [migration(args.artifacts / "migrations", policy, enabled)
                 for policy in ("BLOCK", "ASK", "ALLOW") for enabled in ("false", "true")]
    result = dict(revision=RELEASE, control=CONTROL, build_run=51966778479, migration_revision=MIGRATION,
                  migration_run=51966797051,
                  github_jvm=suites, migration_full_debug_x86_64=scenarios, physical_c37=False,
                  android_tv=android_tv(args.artifacts / "migrations" / "tcl-android-fixtures"))
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
