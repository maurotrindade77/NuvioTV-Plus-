#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
mkdir -p out
export LAB_TEMP="$(mktemp -d "$PWD/ephemeral.XXXXXXXX")"
trap 'if [[ -n "${server_pid:-}" ]]; then kill "$server_pid" 2>/dev/null || true; fi; rm -f -- "$LAB_TEMP"/{localhost.key,localhost.pem,trust.jks,port,second}; rmdir "$LAB_TEMP"' EXIT
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=localhost -addext 'subjectAltName=DNS:localhost,IP:127.0.0.1' -keyout "$LAB_TEMP/localhost.key" -out "$LAB_TEMP/localhost.pem" 2>/dev/null
keytool -importcert -noprompt -storetype JKS -keystore "$LAB_TEMP/trust.jks" -file "$LAB_TEMP/localhost.pem" -storepass changeit
echo 'path,protocol,alternate_ua,status' > out/https.csv
echo 'phase,case,reader,protocol,code,referer,origin,auth,cookie,custom,lang' > out/routes-wire.csv
node tls.cjs &
server_pid=$!
for i in {1..50}; do if test -s "$LAB_TEMP/port" && test -s "$LAB_TEMP/second"; then break; fi; sleep .1; done
export LAB_PORT=$(cat "$LAB_TEMP/port")
test -n "$LAB_PORT"
bash lab/run.sh "$1" "$2"
