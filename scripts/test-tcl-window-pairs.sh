#!/usr/bin/env bash
# Sourced by the isolated TCL runner after lab.sh. Every Gradle invocation reinstalls both APKs.
set -euo pipefail
assemble_both
failed=0
if [[ "$C17_LAB" == vod* ]]; then
order="A C B D"
if [[ "$C17_LAB" == vod2 ]]; then order="D B C A"; fi
if [[ "$C17_LAB" == vod3 ]]; then order="C A D B"; fi
for edition in $order; do
    select_mode "$edition"
    if ! run_lab "${C17_LAB}-$edition" "$vod_methods"; then
        # Keep the original XML. Only retry the known parallel seek timeout,
        # with the same APK, selection and deadlines in a clean installation.
        if [[ -s "$results/${C17_LAB}-$edition/installation.txt" ]] && python3 - "$results/${C17_LAB}-$edition" <<'PYTEST'
import pathlib, sys, xml.etree.ElementTree as ET
cases = [t for p in pathlib.Path(sys.argv[1]).glob("TEST-*.xml") for t in ET.parse(p).findall("testcase")]
errors = [(c.get("name"), e.text or "") for c in cases for e in c if e.tag in ("failure", "error", "skipped")]
assert len(errors) == 1 and errors[0][0] == "c17MovieParallel" and "Timed out at C17" in errors[0][1]
PYTEST
        then
            run_lab "${C17_LAB}-retry-$edition" "$vod_methods" || failed=1
        else
            failed=1
        fi
    fi
done
exit "$failed"
fi
round=0
for edition in A B C D B D A C C A D B; do
    round=$((round+1))
    select_mode "$edition"
    if [[ "$PWD" == "$control" ]]; then expected=$base; else expected=$GITHUB_SHA; fi
    target="$results/window/$round-$edition"
    if ! run_lab "window/$round-$edition" "$package.WindowPairTest"; then
        if [[ -s "$target/installation.txt" ]] && python3 - "$target" <<'PYTEST'
import pathlib, sys, xml.etree.ElementTree as ET
cases = [t for p in pathlib.Path(sys.argv[1]).glob("TEST-*.xml") for t in ET.parse(p).findall("testcase")]
errors = [(c.get("name"), e.text or "") for c in cases for e in c if e.tag in ("failure", "error", "skipped")]
assert len(errors) == 1 and errors[0][0] == "delayInsideWindow" and "Timed out at " in errors[0][1]
PYTEST
        then
            target="$results/window/retry-$round-$edition"
            run_lab "window/retry-$round-$edition" "$package.WindowPairTest" || failed=1
        else
            failed=1
        fi
    fi
    test "$(cat "$target/revision.txt")" = "$expected" || failed=1
    test "$(grep -c 'C16Window.*loss=' "$target/observations.txt")" = 2 || failed=1
    python3 - "$target" <<'PY' || failed=1
import sys, pathlib, xml.etree.ElementTree as ET
tests = [t for p in pathlib.Path(sys.argv[1]).glob("TEST-*.xml") for t in ET.parse(p).findall("testcase")]
assert sorted(t.get('name') for t in tests) == ['delayInsideWindow', 'segmentOutsideWindow']
assert not any(e.tag in ("failure", "error", "skipped") for t in tests for e in t)
PY
done
for edition in D C B A; do
    select_mode "$edition"
    run_lab "boundary/edge-$edition" "$package.WindowBoundaryTest" || failed=1
done
exit "$failed"
