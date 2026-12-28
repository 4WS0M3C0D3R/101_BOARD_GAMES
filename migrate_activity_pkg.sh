#!/usr/bin/env bash
set -euo pipefail

OLD_PKG="com.neo.boardgames101"
NEW_PKG="com.neo.allinonegames"
OLD_DIR="android/app/src/main/java/com/neo/boardgames101"
NEW_DIR="android/app/src/main/java/com/neo/allinonegames"
MANIFEST="android/app/src/main/AndroidManifest.xml"
GRADLE_KTS="android/app/build.gradle.kts"

DRY_RUN=0
if [[ "${1:-}" == "--dry-run" ]]; then
  DRY_RUN=1
fi

if [[ ! -f "$MANIFEST" || ! -f "$GRADLE_KTS" ]]; then
  echo "ERROR: Run this script from the repository root containing $MANIFEST and $GRADLE_KTS" >&2
  exit 1
fi

if [[ ! -f "$OLD_DIR/MainActivity.kt" && ! -f "$NEW_DIR/MainActivity.kt" ]]; then
  echo "ERROR: MainActivity.kt not found in either $OLD_DIR or $NEW_DIR" >&2
  exit 1
fi

BACKUP_DIR=".migration_backups/$(date +%Y%m%d_%H%M%S)"
echo "Mode: $([[ $DRY_RUN -eq 1 ]] && echo 'DRY-RUN' || echo 'APPLY')"
echo "Backup target: $BACKUP_DIR"

run_cmd() {
  if [[ $DRY_RUN -eq 1 ]]; then
    echo "[dry-run] $*"
  else
    eval "$@"
  fi
}

if [[ $DRY_RUN -eq 0 ]]; then
  mkdir -p "$BACKUP_DIR"
  [[ -f "$OLD_DIR/MainActivity.kt" ]] && cp "$OLD_DIR/MainActivity.kt" "$BACKUP_DIR/MainActivity.kt.old"
  [[ -f "$NEW_DIR/MainActivity.kt" ]] && cp "$NEW_DIR/MainActivity.kt" "$BACKUP_DIR/MainActivity.kt.new"
  cp "$MANIFEST" "$BACKUP_DIR/AndroidManifest.xml"
  cp "$GRADLE_KTS" "$BACKUP_DIR/build.gradle.kts"
fi

# 1. Move/update MainActivity.kt safely (no duplicate class left behind)
if [[ -f "$OLD_DIR/MainActivity.kt" ]]; then
  run_cmd "mkdir -p '$NEW_DIR'"
  if [[ -f "$NEW_DIR/MainActivity.kt" ]]; then
    echo "WARN: $NEW_DIR/MainActivity.kt already exists; removing stale $OLD_DIR/MainActivity.kt"
    run_cmd "rm -f '$OLD_DIR/MainActivity.kt'"
  else
    run_cmd "mv '$OLD_DIR/MainActivity.kt' '$NEW_DIR/MainActivity.kt'"
  fi
fi

if [[ -f "$NEW_DIR/MainActivity.kt" ]]; then
  run_cmd "sed -i '1s/^package ${OLD_PKG//./\\.}/package ${NEW_PKG}/' '$NEW_DIR/MainActivity.kt'"
fi

# Remove empty old directory if no files remain
if [[ -d "$OLD_DIR" ]] && [[ -z "$(ls -A "$OLD_DIR" 2>/dev/null)" ]]; then
  run_cmd "rmdir '$OLD_DIR'"
fi

# 2. Update AndroidManifest.xml activity name only (keep applicationId / fileprovider intact)
if [[ -f "$MANIFEST" ]]; then
  if [[ $DRY_RUN -eq 1 ]]; then
    echo "[dry-run] update $MANIFEST activity name: $OLD_PKG.MainActivity -> $NEW_PKG.MainActivity"
  else
    OLD_PKG="$OLD_PKG" NEW_PKG="$NEW_PKG" MANIFEST="$MANIFEST" python3 - <<'PY'
import os
from pathlib import Path

p = Path(os.environ["MANIFEST"])
old_pkg = os.environ["OLD_PKG"]
new_pkg = os.environ["NEW_PKG"]

txt = p.read_text(encoding="utf-8")
updated = txt.replace('android:name=".MainActivity"', f'android:name="{new_pkg}.MainActivity"')
updated = updated.replace(f'android:name="{old_pkg}.MainActivity"', f'android:name="{new_pkg}.MainActivity"')
if updated != txt:
    p.write_text(updated, encoding="utf-8")
print("Manifest check complete; changed=" + str(updated != txt))
PY
  fi
fi

# 3. Scan scripts/workflows/tests for stale class references (report only; do not blind-replace namespace/applicationId)
echo "--- Scanning for stale ${OLD_PKG}.MainActivity references ---"
grep -rn "${OLD_PKG}\.MainActivity" android/ .github/ PUSH_COMPILE.sh 2>/dev/null || echo "None found."

# 4. Guard against duplicate MainActivity declarations
DUPES=$(find android/app/src -name "MainActivity.kt" -o -name "MainActivity.java" 2>/dev/null | wc -l | tr -d ' ')
echo "MainActivity source files found: $DUPES"
if [[ "$DUPES" -gt 1 ]]; then
  echo "ERROR: Multiple MainActivity files detected; resolve duplicates before compiling." >&2
  exit 2
fi

# 5. Verify namespace & applicationId stay untouched for in-place upgrades
grep -E 'namespace\s*=|applicationId\s*=' "$GRADLE_KTS" || true

echo "Done."