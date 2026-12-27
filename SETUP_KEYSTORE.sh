#!/usr/bin/env bash
set -euo pipefail

REPO_SLUG="${REPO_SLUG:-4WS0M3C0D3R/ALL_IN_ONE_GAMES}"
KEYSTORE_PATH="${KEYSTORE_PATH:-$HOME/board-games-101.jks}"
KEY_ALIAS="${KEY_ALIAS:-boardgames}"
KEYSTORE_OUT_DIR="${KEYSTORE_OUT_DIR:-$HOME/storage/shared/Download/ALL_IN_ONE_GAMES}"
LOCAL_KEYSTORE_COPY="${KEYSTORE_OUT_DIR}/board-games-101.jks"
VALIDITY_DAYS="${VALIDITY_DAYS:-10000}"

echo "========================================"
echo "  ALL IN ONE GAMES — Keystore Setup"
echo "  Repo:      $REPO_SLUG"
echo "  Keystore:  $KEYSTORE_PATH"
echo "  Alias:     $KEY_ALIAS"
echo "========================================"

if ! command -v keytool >/dev/null 2>&1; then
  echo "Error: keytool not found. Install openjdk-17 or Android SDK JDK in Termux."
  exit 1
fi

if [ -f "$KEYSTORE_PATH" ]; then
  echo "Existing keystore found at $KEYSTORE_PATH. Skipping generation."
else
  echo "Generating new RSA 2048 keystore..."
  mkdir -p "$(dirname "$KEYSTORE_PATH")"
  keytool -genkeypair -v \
    -keystore "$KEYSTORE_PATH" \
    -alias "$KEY_ALIAS" \
    -keyalg RSA \
    -keysize 2048 \
    -validity "$VALIDITY_DAYS"
fi

mkdir -p "$KEYSTORE_OUT_DIR"
cp -f "$KEYSTORE_PATH" "$LOCAL_KEYSTORE_COPY"
chmod 600 "$KEYSTORE_PATH" "$LOCAL_KEYSTORE_COPY" 2>/dev/null || true

echo "Saved keystore copies:"
echo "  - $KEYSTORE_PATH"
echo "  - $LOCAL_KEYSTORE_COPY"
echo ""
echo "Keystore certificate fingerprints:"
keytool -list -v -keystore "$KEYSTORE_PATH" -alias "$KEY_ALIAS" | grep -E "Alias name|Valid from|SHA1:|SHA256:" || true

if command -v base64 >/dev/null 2>&1; then
  B64_FILE="${KEYSTORE_PATH}.b64"
  base64 -w 0 "$KEYSTORE_PATH" > "$B64_FILE" 2>/dev/null || base64 "$KEYSTORE_PATH" | tr -d '\n' > "$B64_FILE"
  chmod 600 "$B64_FILE"
  echo "Saved Base64 payload to: $B64_FILE"
fi

echo ""
if command -v gh >/dev/null 2>&1; then
  echo "Uploading GitHub Actions secrets to $REPO_SLUG..."
  if [ -f "${KEYSTORE_PATH}.b64" ]; then
    gh secret set KEYSTORE_BASE64 --repo "$REPO_SLUG" < "${KEYSTORE_PATH}.b64"
  else
    base64 -w 0 "$KEYSTORE_PATH" | gh secret set KEYSTORE_BASE64 --repo "$REPO_SLUG"
  fi
  gh secret set KEY_ALIAS --body "$KEY_ALIAS" --repo "$REPO_SLUG"
  gh secret set KEYSTORE_PASSWORD --repo "$REPO_SLUG"
  gh secret set KEY_PASSWORD --repo "$REPO_SLUG"
  echo "Secrets uploaded to $REPO_SLUG."
else
  echo "gh CLI not found. Upload these secrets manually at:"
  echo "  https://github.com/${REPO_SLUG}/settings/secrets/actions"
  echo "  - KEYSTORE_BASE64  (contents of ${KEYSTORE_PATH}.b64)"
  echo "  - KEY_ALIAS        ($KEY_ALIAS)"
  echo "  - KEYSTORE_PASSWORD"
  echo "  - KEY_PASSWORD"
fi
