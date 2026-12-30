#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT
if command -v javac >/dev/null 2>&1; then
  COMPILER=(javac --release 8)
else
  # Minimal JRE images may expose compiler module without the ct.sym archive.
  COMPILER=(java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8)
fi
"${COMPILER[@]}" -d "$TMP_DIR" \
  apps/tv-android/app/src/main/java/vn/nhaccon/multitv/tv/control/*.java \
  apps/tv-android/app/src/main/java/vn/nhaccon/multitv/tv/pairing/*.java \
  tests/jvm/DailyCommandTest.java tests/jvm/PairingTest.java
java -cp "$TMP_DIR" DailyCommandTest
java -cp "$TMP_DIR" PairingTest
