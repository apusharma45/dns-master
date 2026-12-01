#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")"
source_dir="$(cd -- "${1:?Pass the path to your dnstt source checkout}" && pwd)"
output="$PWD/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$output"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
cd "$source_dir"
CGO_ENABLED=0 GOOS=android GOARCH=arm64 go build -trimpath -o "$temp/libdnstt_client.so" ./dnstt-client
install -m 755 "$temp/libdnstt_client.so" "$output/libdnstt_client.so"
