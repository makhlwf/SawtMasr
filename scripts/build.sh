#!/usr/bin/env bash
# Builds a signed release APK locally.
#
#   SAWT_STORE_FILE=/secure/release.keystore \
#   SAWT_STORE_PASSWORD=... SAWT_KEY_ALIAS=sawtmasr SAWT_KEY_PASSWORD=... \
#   scripts/build.sh 1.1.0
#
# The version is optional; without it the defaults in app/build.gradle.kts are
# used. Output: app/build/outputs/apk/release/*.apk
set -euo pipefail
cd "$(dirname "$0")/.."
VERSION="${1:-}"
CODE=""
if [ -n "$VERSION" ]; then
  MAJOR=${VERSION%%.*}; REST=${VERSION#*.}; MINOR=${REST%%.*}; PATCH=${REST#*.}; PATCH=${PATCH%%-*}
  CODE=$(( MAJOR * 10000 + MINOR * 100 + PATCH ))
fi
ARGS=(--no-daemon --stacktrace assembleRelease)
[ -n "$VERSION" ] && ARGS+=("-PversionName=$VERSION")
[ -n "$CODE" ] && ARGS+=("-PversionCode=$CODE")
./gradlew "${ARGS[@]}"
APK=$(find app/build/outputs/apk/release -name '*.apk' | head -1)
if [ -z "$APK" ]; then echo "No APK was produced." >&2; exit 1; fi
echo
echo "APK:     $APK"
echo "SHA-256: $(sha256sum "$APK" | cut -d' ' -f1)"
echo "Size:    $(du -h "$APK" | cut -f1)"
