#!/usr/bin/env bash
# Run once per Plus checkout. Arguments: official git clone, C28|C29, runtime classpath file.
set -euo pipefail
dir=$(cd "$(dirname "$0")" && pwd)
official=$1
phase=$2
cpfile=$(realpath "$3")
case "$phase" in
    C28) rev=d974cacde72e384437e1ef0e931bf76bc150441a ;;
    C29) rev=c542a142f0452bb269e8dba6a07e9bc5408b68ba ;;
    *) exit 1 ;;
esac
git diff --exit-code "$rev" -- app/src/main app/libs app/build.gradle.kts
tmp=$(mktemp -d)
p=app/src/main/java/com/nuvio/tv/ui/screens/player
for f in PlayerPlaybackNetworking PlaybackConnectionEvents LoggingDataSource HlsParameterSetInitDataSource; do
    git -C "$official" show "e9b3c51ed30a465669f9959badca8f7e3ff173cf:$p/$f.kt" |
        sed -e 's/^package com.nuvio.tv.ui.screens.player$/package study.dev\nimport com.nuvio.tv.ui.screens.player.*/' > "$tmp/$f.kt"
done
cp "$dir/run.sh" "$tmp/"
cp "$dir/Compare.kt" "$tmp/"
if [[ "$phase" == C29 ]]; then
    sed -i 's/"C28"/"C29"/g;s/check(observed==(app=="dev" || a===end))/check(observed)/' "$tmp/Compare.kt"
fi
bash "$tmp/run.sh" "$cpfile"
awk -F, -v edition="$phase" 'NR == 1 || $3 == "dev" || $3 == edition' "$dir/headers.csv" > "$tmp/expected.csv"
diff -u <(sort "$tmp/expected.csv") <(sort "$tmp/origin.csv")
printf 'Verified %s in %s\n' "$phase" "$tmp"
