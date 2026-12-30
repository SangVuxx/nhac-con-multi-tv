#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ -d android ]]; then
  echo "Refusing to replace existing android scaffold" >&2; exit 1
fi
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
flutter create --platforms android --org vn.nhaccon.multitv --project-name nhac_con_admin_mobile --no-pub "$tmp"
cp -a "$tmp/android" android
python3 - <<'PY'
from pathlib import Path
p = Path('android/app/src/main/AndroidManifest.xml')
s = p.read_text()
s = s.replace('<application', '<uses-permission android:name="android.permission.INTERNET" />\n    <uses-permission android:name="android.permission.CAMERA" />\n    <uses-feature android:name="android.hardware.camera" android:required="false" />\n    <application android:allowBackup="false" android:usesCleartextTraffic="false"', 1)
s = s.replace('android:label="nhac_con_admin_mobile"', 'android:label="Nhắc Con Admin (Pilot)"')
p.write_text(s)
p = Path('android/app/build.gradle.kts')
s = p.read_text().replace('minSdk = flutter.minSdkVersion', 'minSdk = 23')
p.write_text(s)
PY
