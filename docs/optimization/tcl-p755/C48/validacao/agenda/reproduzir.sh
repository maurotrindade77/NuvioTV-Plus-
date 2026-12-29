#!/usr/bin/env bash
set -euo pipefail
dir=$(cd "$(dirname "$0")" && pwd)
src=$(realpath "$1")/app/src/main/java/com/nuvio/tv/ui/screens/livetv
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
cat > Extrato.kt <<'KOTLIN'
package com.nuvio.tv.ui.screens.livetv
import okhttp3.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
KOTLIN
sed -n '/^internal const val MINUTE/,/^internal interface SportsSource/{ /^internal interface/!p; }' "$src/SportsSchedule.kt" >> Extrato.kt
echo 'internal fun compiledClient() =' >> Extrato.kt
sed -n '/^        OkHttpClient.Builder()/,/}.build()/p' "$src/SportsSchedule.kt" | sed 's/\.withAppDns()//' >> Extrato.kt
java -XX:ActiveProcessorCount=2 -Xmx1100m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$CP" "$src/DailySports.kt" Extrato.kt "$dir/Agenda.kt" -d out
java -cp "out:$CP" com.nuvio.tv.ui.screens.livetv.AgendaKt
