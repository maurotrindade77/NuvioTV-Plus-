set -eu
cat media/000{70,71,72,73,74}.ts > normal.ts
cat media/000{65,66,67,68,69}.ts > alterado.ts
ffmpeg -nostdin -v error -y -i normal.ts -i alterado.ts -map 0:v:0 -map 1:a:0 -c copy -f mpegts som.ts
