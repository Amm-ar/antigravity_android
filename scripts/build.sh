#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

GRADLE_CMD="./gradlew"
if [[ ! -x "$GRADLE_CMD" ]]; then
  GRADLE_CMD="gradle"
fi

echo "==> Running unit tests"
"$GRADLE_CMD" testDebugUnitTest

if [[ "${1:-}" == "--test-only" ]]; then
  echo "==> Done (test-only mode)"
  exit 0
fi

echo "==> Building debug APK"
"$GRADLE_CMD" assembleDebug

echo "==> Build succeeded! APK output:"
find app/build/outputs/apk/debug -name "*.apk" 2>/dev/null || true
