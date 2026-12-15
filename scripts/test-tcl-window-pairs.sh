#!/usr/bin/env bash
# Sourced by the isolated TCL runner after lab.sh. Every Gradle invocation reinstalls both APKs.
set -euo pipefail
control_tree
failed=0
for edition in C18 off on; do
    if [[ "$edition" == C18 ]]; then cd "$control"; else cd "$root"; fi
    assemble_lab
    if ! run_lab "vod-$edition" "$vod_methods"; then
        # Keep the original XML. Only retry the known parallel seek timeout,
        # with the same APK, selection and deadlines in a clean installation.
        if [[ -s "$results/vod-$edition/installation.txt" ]] && python3 - "$results/vod-$edition" <<'PYTEST'
import pathlib, sys, xml.etree.ElementTree as ET
cases = [t for p in pathlib.Path(sys.argv[1]).glob("TEST-*.xml") for t in ET.parse(p).findall("testcase")]
errors = [(c.get("name"), e.text or "") for c in cases for e in c if e.tag in ("failure", "error", "skipped")]
assert len(errors) == 1 and errors[0][0] == "c17MovieParallel" and "Timed out at C17" in errors[0][1]
PYTEST
        then
            run_lab "vod-retry-$edition" "$vod_methods" || failed=1
        else
            failed=1
        fi
    fi
done
round=0
for edition in C18 off on on C18 off off on C18; do
    round=$((round+1))
    if [[ "$edition" == C18 ]]; then cd "$control"; expected=$base; else cd "$root"; expected=$GITHUB_SHA; fi
    target="$results/window/$round-$edition"
    run_lab "window/$round-$edition" "$package.WindowPairTest" || failed=1
    test "$(cat "$target/revision.txt")" = "$expected" || failed=1
    test "$(grep -c 'C16Window.*loss=' "$target/observations.txt")" = 2 || failed=1
    python3 - "$target" <<'PY' || failed=1
import sys, pathlib, xml.etree.ElementTree as ET
tests = [t for p in pathlib.Path(sys.argv[1]).glob("TEST-*.xml") for t in ET.parse(p).findall("testcase")]
assert sorted(t.get('name') for t in tests) == ['delayInsideWindow', 'segmentOutsideWindow']
assert not any(e.tag in ("failure", "error", "skipped") for t in tests for e in t)
PY
done
for edition in on off C18; do
    if [[ "$edition" == C18 ]]; then cd "$control"; else cd "$root"; fi
    run_lab "boundary/edge-$edition" "$package.WindowBoundaryTest" || failed=1
done
exit "$failed"
