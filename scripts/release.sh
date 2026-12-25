#!/usr/bin/env bash
# Publishes a release: tags the current commit and pushes the tag, which starts
# .github/workflows/release.yml (signed APK + latest.json + GitHub Release).
#
#   scripts/release.sh 2.0.2 "ملاحظات الإصدار"
#
# The APK is built and signed in CI, so no keystore is needed on this machine.
set -euo pipefail
cd "$(dirname "$0")/.."
VERSION="${1:?usage: scripts/release.sh <version> [notes]}"
NOTES="${2:-إصدار $VERSION من صوت الأخبار}"
TAG="v$VERSION"
if [ -n "$(git status --porcelain)" ]; then
  echo "Working tree is dirty. Commit first." >&2; exit 1
fi
if git rev-parse "$TAG" >/dev/null 2>&1; then
  echo "Tag $TAG already exists." >&2; exit 1
fi
git tag -a "$TAG" -m "$NOTES"
git push origin "$TAG"
echo "Pushed $TAG. The Release workflow builds the signed APK and publishes it:"
echo "  https://github.com/makhlwf/SawtMasr/releases/tag/$TAG"
