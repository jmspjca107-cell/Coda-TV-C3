#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

# 1. Resolve Android SDK directory
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK_DIR" && -f "$PROJECT_ROOT/local.properties" ]]; then
  SDK_DIR="$(grep -E '^sdk\.dir=' "$PROJECT_ROOT/local.properties" | head -n1 | cut -d= -f2- | tr -d '\r' | sed 's/\\:/:/g; s/\\\\/\//g')"
fi
if [[ -z "$SDK_DIR" && -d "$HOME/Library/Android/sdk" ]]; then
  SDK_DIR="$HOME/Library/Android/sdk"
fi
if [[ -z "$SDK_DIR" || ! -d "$SDK_DIR/build-tools" ]]; then
  echo "Error: Android SDK build-tools not found. Set ANDROID_HOME or local.properties (sdk.dir)." >&2
  exit 1
fi

if [[ -d "$SDK_DIR/build-tools/35.0.0" ]]; then
  BUILD_TOOLS="$SDK_DIR/build-tools/35.0.0"
else
  LATEST_BT="$(ls -1 "$SDK_DIR/build-tools" | sort -V | tail -n1)"
  BUILD_TOOLS="$SDK_DIR/build-tools/$LATEST_BT"
fi

# 2. Extract version (e.g. 2.1.6 from '2.1.6-c3tv')
RAW_VER="$(grep -E "versionName[[:space:]]+['\"][^'\"]+['\"]" "$PROJECT_ROOT/app/build.gradle" | head -n1 | sed -E "s/.*versionName[[:space:]]+['\"]([^'\"]+)['\"].*/\1/")"
VER="${1:-${RAW_VER%-c3tv}}"
if [[ -z "$VER" ]]; then
  echo "Error: Could not determine version from app/build.gradle" >&2
  exit 1
fi

UNSIGNED="$PROJECT_ROOT/app/build/outputs/apk/release/app-release-unsigned.apk"
if [[ ! -f "$UNSIGNED" ]]; then
  echo "Error: Unsigned APK not found at $UNSIGNED" >&2
  echo "Run './gradlew assembleRelease' first." >&2
  exit 1
fi

KEYSTORE="$PROJECT_ROOT/signing/coda-tv-release.p12"
KS_ENV_FILE="$PROJECT_ROOT/signing/keystore.env"
KS_PASS="${CODA_KS_PASS:-}"
KS_ALIAS="${CODA_KS_ALIAS:-coda-tv}"

if [[ -z "$KS_PASS" && -f "$KS_ENV_FILE" ]]; then
  while IFS= read -r line || [[ -n "$line" ]]; do
    line="${line%$'\r'}"
    if [[ "$line" =~ ^[[:space:]]*CODA_KS_PASS=(.+)$ ]]; then
      KS_PASS="${BASH_REMATCH[1]}"
    elif [[ "$line" =~ ^[[:space:]]*CODA_KS_ALIAS=(.+)$ ]]; then
      KS_ALIAS="${BASH_REMATCH[1]}"
    fi
  done < "$KS_ENV_FILE"
fi

if [[ ! -f "$KEYSTORE" ]]; then
  echo "Error: Keystore not found at $KEYSTORE (copy signing/ from Windows first)." >&2
  exit 1
fi
if [[ -z "$KS_PASS" ]]; then
  echo "Error: Missing CODA_KS_PASS (set env var or signing/keystore.env)." >&2
  exit 1
fi

mkdir -p "$PROJECT_ROOT/release"
ALIGNED="$PROJECT_ROOT/release/Coda-TV-C3-${VER}-aligned.apk"
OUTPUT="$PROJECT_ROOT/release/Coda-TV-C3-${VER}.apk"

rm -f "$ALIGNED" "$OUTPUT"

"$BUILD_TOOLS/zipalign" -f -p 4 "$UNSIGNED" "$ALIGNED"

"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass "pass:$KS_PASS" \
  --key-pass "pass:$KS_PASS" \
  --ks-key-alias "$KS_ALIAS" \
  --min-sdk-version 23 \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled false \
  --v4-signing-enabled false \
  --out "$OUTPUT" "$ALIGNED"

rm -f "$ALIGNED"

echo "=== Signature Verification ==="
"$BUILD_TOOLS/apksigner" verify --verbose "$OUTPUT"
echo "=== Alignment Check ==="
"$BUILD_TOOLS/zipalign" -c -v 4 "$OUTPUT" | tail -n 3
echo "=== Release Artifact ==="
SIZE_BYTES="$(wc -c < "$OUTPUT" | tr -d ' ')"
SHA256="$(shasum -a 256 "$OUTPUT" | awk '{print $1}')"
echo "Path      : $OUTPUT"
echo "sizeBytes : $SIZE_BYTES"
echo "sha256    : $SHA256"
