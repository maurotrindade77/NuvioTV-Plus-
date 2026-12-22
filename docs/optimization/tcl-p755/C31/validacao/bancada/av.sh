#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
cpfile=$(realpath "$1")
jar=$(realpath "$2")
out=$3
mkdir -p "$out"
cd "$out"
for part in '00000:first' '00001:second'; do
  name=$(echo "$part"|cut -d: -f2)
  ffmpeg -v error -y -i "$MEDIA/$(echo "$part"|cut -d: -f1).ts" -c copy -f mpegts "$name.ts"
done
python3 "$here/strip.py"
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0; do
  j=$(find "$GRADLE_USER_HOME/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
  test -f "$j"
  kc="$kc:$j"
done
java -Xmx1g -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$jar:$(cat "$cpfile")" -Xfriend-paths="$jar" -jvm-target 17 -d compiled "$here/AV.kt"
java -Xmx1g -cp "compiled:$jar:$(cat "$cpfile")" org.junit.runner.JUnitCore com.nuvio.tv.ui.screens.player.AV
for item in second.ts out-*.ts; do
  ffmpeg -v error -xerror -threads 1 -i "$item" -map 0:v -map 0:a -c:v rawvideo -threads 1 -c:a pcm_s16le -f streamhash -hash sha256 - > "$item.hash"
  cmp second.ts.hash "$item.hash"
  ffprobe -v error -count_frames -show_entries stream=codec_name,width,height,nb_read_frames -of csv "$item" |grep '^stream' > "$item.count"
  cmp second.ts.count "$item.count"
done
cat second.ts.count second.ts.hash
