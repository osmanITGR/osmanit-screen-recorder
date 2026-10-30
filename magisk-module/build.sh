#!/bin/bash
# Assembles the Magisk module zip from the already-built, signed Screen Recorder Premium release APK.
# Only the premium edition has the Calls tab; the Play edition has no use for a priv-app mount.
# Run from the repo root: bash magisk-module/build.sh
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MODULE_DIR="$REPO_ROOT/magisk-module"
APK_SRC="$REPO_ROOT/app/build/outputs/apk/premium/release/app-premium-release.apk"
APK_DEST_DIR="$MODULE_DIR/system/priv-app/ScreenRecorder"
OUT_ZIP="$REPO_ROOT/screenrecorder-magisk-module.zip"

if [ ! -f "$APK_SRC" ]; then
  echo "Release APK not found at $APK_SRC"
  echo "Build it first: ./gradlew.bat :app:assemblePremiumRelease"
  exit 1
fi

mkdir -p "$APK_DEST_DIR"
cp "$APK_SRC" "$APK_DEST_DIR/ScreenRecorder.apk"

rm -f "$OUT_ZIP"
cd "$MODULE_DIR"
zip -r -X "$OUT_ZIP" \
  module.prop customize.sh \
  META-INF system \
  -x "*.DS_Store"

echo "Wrote $OUT_ZIP"
echo "Flash it from within the Magisk app: Modules -> Install from storage -> select this zip -> reboot"
