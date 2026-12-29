"""Confere os artefatos extraídos do build e das migrações C45 → C46."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
from xml.etree import ElementTree as ET

CONTROL = "5e500b72d2dc09b9135b8705de99d70b6ba0fff7"
RELEASE = "91d8d823ab1ed9ff82aaf10fa9abd8ff2929ea10"
MIGRATION = "91d8d823ab1ed9ff82aaf10fa9abd8ff2929ea10"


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
    handoff = sorted(c.get("name") for c in cases if c.get("classname").endswith(".C38HandoffTest")
                     and not len(c))
    require(len(handoff)==len(set(handoff))==5, "C38 "+file.name)
    live = sorted(c.get("name") for c in cases if c.get("classname").endswith(".C39PlaybackTest")
                  and not len(c))
    require(len(live)==len(set(live))==5, "C39 "+file.name)
    scene = sorted(c.get("name") for c in cases if c.get("classname").endswith(".C40PlaybackTest")
                   and not len(c))
    require(len(scene)==len(set(scene))==8, "C40 "+file.name)
    ret = sorted(c.get("name") for c in cases if c.get("classname").endswith(".C41PlaybackTest") and c.find("skipped") is None)
    require(len(ret)==len(set(ret))==8, "C41 "+file.name)
    protected = sorted(c.get("name") for c in cases if c.get("classname").endswith(".C42PlaybackTest")
                       and c.find("skipped") is None)
    require(len(protected)==len(set(protected))==8, "C42 "+file.name)
    switches = [c for c in cases if c.get("classname").endswith(".C43PlaybackTest") and not len(c)]
    names43 = sorted(c.get("name") for c in switches)
    require(len(names43)==len(set(names43))==6, "C43 "+file.name)
    added44 = {}
    for name, count in (("C44HlsPlaybackTest", 14), ("C44VodPlaybackTest", 11), ("C44HttpPlaybackTest", 14)):
        methods = sorted(c.get("name") for c in cases if c.get("classname").endswith("."+name) and not len(c))
        require(len(methods)==len(set(methods))==count, name)
        added44[name]=methods
    added45=sorted(c.get("name") for c in cases if c.get("classname").endswith(".C45PlaybackTest") and not len(c))
    require(len(added45)==len(set(added45))==6,"C45 "+file.name)
    added46={}
    for name, count in (("C46GatewayTest",3),("C46RenewalTest",1),("C46PlaybackTest",4),("C46ManifestTest",8)):
        methods = sorted(c.get("name") for c in cases if c.get("classname").endswith("."+name) and not len(c))
        require(len(methods)==len(set(methods))==count,name+" "+file.name)
        added46[name]=methods
    return dict(C46=added46,C45=added45,C44=added44,C43=names43,C42=protected,C41=ret,C40=scene,C39=live,C38=handoff,C37=features,C36=episodes,C35=added,C34=current,C33=new, **counts, passed=len(cases)-len(skipped), ignored=skipped, C32=names,
                xml_sha256=sha256(file.read_bytes()).hexdigest())


def migration(folder, policy, enabled, target=MIGRATION):
    lab = folder / f"tcl-upgrade-{policy}-{enabled}"
    phases = {}
    require((lab / "android-sdk.txt").read_text().strip() == "36", lab)
    require((lab / "abis.txt").read_text().split(",")[0].strip() == "x86_64", lab)
    for step in ("seed", "update", "reopen", "restart"):
        path = lab / "upgrade" / f"{enabled}-{step}"
        revision, code = (CONTROL, 1130) if step == "seed" else (target, 1131)
        require((path / "revision.txt").read_text().strip() == revision, path)
        observation = (path / "observations.txt").read_text()
        require("OK (1 test)" in (path / "instrument.txt").read_text(), path)
        require(f"upgrade={step} schema=2 code={code} persisted={enabled} actual={enabled} count=10 bytes=11000" in observation, path)
        require(f"migration profiles=3 shared=1 recent=3 favorites=3 resume=3 http={policy} isolated=3 dns={enabled} permissions=ok buffer=3 controls=3 journal=3" in observation, path)
        app, = re.findall(r"^com\.nuviodebug\.com ([a-f0-9]{64})$", (path / "installation.txt").read_text(), re.M)
        phases[step] = app
    require(len(set(phases.values())) == 2 and phases["update"] == phases["reopen"] == phases["restart"], lab)
    ready = [line.split() for line in (path / "readiness.tsv").read_text().splitlines()]
    require(len(ready)>=2 and ready[-1][1:]==ready[-2][1:] and ready[-1][1]=="ready", path)
    require(6000 <= int(ready[-1][0]) <= 60000, path)
    boot = json.loads((path / "restart.json").read_text())
    require(boot["passed"] and boot["same_boot"] and boot["exit_reason"]=="NONE", path)
    events = [row[2] for row in boot["events_ms_pid"]]
    return dict(policy=policy, readiness_ms=int(ready[-1][0]), boot_events=events, exit_reason=boot["exit_reason"], enabled=enabled=="true", phases=list(phases), control_debug=phases["seed"],
                candidate_debug=phases["update"])


def android_tv(folder, tree="2716bb452fb1180258802fdbb681c4b7d9d880fe"):
    require((folder/"tree.txt").read_text().strip()==tree, "Árvore")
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
            require(any(t.get("name")=="liveReturnUsesThePreviousSourceOnExplicitConfirmationOnly"
                        for t in tests), "Retorno à fonte anterior")
            require(any(t.get("name")=="liveChangeDefaultsToStayingAndNeedsAnExplicitSwitch"
                        for t in tests), "Confirmação de troca ao vivo")
            require(any(t.get("name")=="checkedChoiceRefreshesExpiredEvidenceOnceAndStaysOnFailure"
                        for t in tests), "Permanência em caso de falha")
            focus = sorted(t.get("name") for t in tests
                           if t.get("classname").endswith(".SourceNavigationDuringSearchTest"))
            require(focus == ["burstOfDirectionsUsesTheLastRequestedRowAndSkipsUnavailableOnes", "inPlayer", "initial", "liveTabsSkipPendingAndFailedProvidersWithoutReloading", "nextEpisode"], "Navegação durante a busca")
            results["suite"]["during_search"] = focus
            dns = sorted(t.get("name") for t in tests if t.get("classname").endswith(".DnsDiagnosticLayoutTest"))
            require(dns == ["longIpv6RouteDurationAndResolvedAddressFitTheDiagnostic","moreAddressesCanBeRevealedAndCollapsedWithoutRepeatingProbe"], "DNS")
            results["suite"]["dns"] = dns
            vod = sorted(t.get("name") for t in tests if t.get("classname").endswith(".C44VodSeekAndroidTest"))
            require(vod == ["directRangeAndResume","persistent502PauseRebuildAndResume","transient502AndResume"], "VOD C44")
            results["suite"]["vod"] = vod
    require(len(results)==6 and results["suite"]["passed"]==96, "Android TV")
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
    require(suites["testFullReleaseUnitTest"]["C38"] == suites["testFullDebugUnitTest"]["C38"], "C38")
    require(suites["testFullReleaseUnitTest"]["C39"] == suites["testFullDebugUnitTest"]["C39"], "C39")
    require(suites["testFullReleaseUnitTest"]["C40"] == suites["testFullDebugUnitTest"]["C40"], "C40")
    require(suites["testFullReleaseUnitTest"]["C41"] == suites["testFullDebugUnitTest"]["C41"], "C41")
    require(suites["testFullReleaseUnitTest"]["C42"] == suites["testFullDebugUnitTest"]["C42"], "C42")
    require(suites["testFullReleaseUnitTest"]["C43"] == suites["testFullDebugUnitTest"]["C43"], "C43")
    require(suites["testFullReleaseUnitTest"]["C44"] == suites["testFullDebugUnitTest"]["C44"], "C44")
    require(suites["testFullReleaseUnitTest"]["C45"] == suites["testFullDebugUnitTest"]["C45"], "C45")
    require(suites["testFullReleaseUnitTest"]["C46"] == suites["testFullDebugUnitTest"]["C46"], "C46")
    audit = args.artifacts/"primeira/tcl-repair-C-audit"
    for name in ("c41-return.txt","c43-return.txt"):
        path, = audit.rglob(name)
        require("OK (1 test)" in path.read_text(),name)
    scenarios = [migration(args.artifacts / "primeira", policy, enabled)
                 for policy in ("BLOCK", "ASK", "ALLOW") for enabled in ("false", "true")]
    result = dict(revision=RELEASE, control=CONTROL, build_run=52416293079, migration_revision=MIGRATION,
                  migration_run=52416296400,
                  github_jvm=suites, migration_full_debug_x86_64=scenarios, physical_c46=False,
                  ui_run=52416296400, ui_revision="91d8d823ab1ed9ff82aaf10fa9abd8ff2929ea10",
                  android_tv=android_tv(args.artifacts / "primeira" / "tcl-android-fixtures"))
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
