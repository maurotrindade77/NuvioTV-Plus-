#!/usr/bin/env bash
# Run from the repository root with a fresh output folder.
set -euo pipefail
mkdir -p "$1"
export C25_WORK="$(cd "$1" && pwd)"
./gradlew --max-workers=3 -Pdebuggable=true -I docs/optimization/tcl-p755/C25/lab/cp.gradle \
 -PtclUnsignedRelease=true :app:testFullDebugUnitTest --tests '*C27PlaybackTest' \
 --tests '*C25PlaybackRepairTest' --tests '*C26ContinuityTest' --tests '*LiveWindowPlaybackRecoveryTest' \
 --tests '*PlaybackNetworkRecoveryTest' --tests '*PlaybackRedirectTest' --tests '*HlsParameterSetInitTest' \
 --tests '*C24RecoveryTest' --tests '*C22RecoveryIntentTest' --tests '*PlaybackSourceRenewalControllerTest' --rerun
