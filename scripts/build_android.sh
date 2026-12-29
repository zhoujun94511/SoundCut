#!/usr/bin/env bash
# SoundCut Android One-Click Build, Packaging & Signing Script (macOS / Linux)
# Usage:
#   ./scripts/build_android.sh [release|debug] [--auto-init-keystore] [--test] [--aab] [--app-id ID] [--install]

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
DIST_DIR="${PROJECT_ROOT}/dist/android"
SIGN_SCRIPT="${SCRIPT_DIR}/sign_keystore.sh"

BUILD_TYPE="release"
FORMAT="apk"
APP_ID=""
AUTO_INIT_KS=0
RUN_TESTS=0
DO_INSTALL=0

if [[ $# -gt 0 && ( "$1" == "debug" || "$1" == "release" ) ]]; then
  BUILD_TYPE="$1"
  shift
fi

while [[ $# -gt 0 ]]; do
  case "$1" in
    --aab)                 FORMAT="aab"; shift ;;
    --app-id)              APP_ID="${2:-}"; shift 2 ;;
    --auto-init-keystore)  AUTO_INIT_KS=1; shift ;;
    --test)                RUN_TESTS=1; shift ;;
    --install)             DO_INSTALL=1; shift ;;
    -h|--help)
      echo "Usage: $0 [release|debug] [--auto-init-keystore] [--test] [--aab] [--app-id ID] [--install]"
      exit 0
      ;;
    *) echo "[ERR] Unknown option: $1" >&2; exit 2 ;;
  esac
done

echo "============================================================"
echo "  SoundCut Android Packaging Pipeline (${BUILD_TYPE} / ${FORMAT})"
echo "============================================================"

# 1. Privacy gate
MANIFEST="${PROJECT_ROOT}/app/src/main/AndroidManifest.xml"
for forbidden in "android.permission.INTERNET" "MANAGE_EXTERNAL_STORAGE" "READ_EXTERNAL_STORAGE" "WRITE_EXTERNAL_STORAGE" "READ_MEDIA_VIDEO" "READ_MEDIA_AUDIO"; do
  if grep -q "$forbidden" "$MANIFEST"; then
    echo "[ERR] Forbidden sensitive permission in AndroidManifest.xml: ${forbidden}" >&2
    exit 1
  fi
done
echo "  [OK]   Privacy gate: Zero network / broad storage permissions"

# 2. Release keystore check
if [[ "$BUILD_TYPE" == "release" ]]; then
  if [[ ! -f "${PROJECT_ROOT}/keystore.properties" && -z "${ANDROID_KEYSTORE_PATH:-}" ]]; then
    if [[ "$AUTO_INIT_KS" -eq 1 ]]; then
      bash "$SIGN_SCRIPT" init
    else
      echo "[ERR] Missing release signing config. Pass --auto-init-keystore or run ./scripts/sign_keystore.sh init" >&2
      exit 1
    fi
  fi
fi

# 3. Run Gradle (local-first --offline, fallback online if needed)
GRADLE_CMD="${PROJECT_ROOT}/gradlew"
[[ ! -x "$GRADLE_CMD" ]] && chmod +x "$GRADLE_CMD"

CAP_TYPE="Debug"
[[ "$BUILD_TYPE" == "release" ]] && CAP_TYPE="Release"

GRADLE_ARGS=()
[[ "$RUN_TESTS" -eq 1 ]] && GRADLE_ARGS+=(":app:testDebugUnitTest" ":app:lintDebug")
if [[ "$FORMAT" == "aab" ]]; then
  GRADLE_ARGS+=(":app:bundle${CAP_TYPE}")
else
  GRADLE_ARGS+=(":app:assemble${CAP_TYPE}")
fi
[[ -n "$APP_ID" ]] && GRADLE_ARGS+=("-PSOUNDCUT_APP_ID=${APP_ID}")

if [[ "$BUILD_TYPE" == "debug" && "$FORMAT" == "apk" ]]; then
  rm -f "${PROJECT_ROOT}/app/build/outputs/apk/debug/app-debug.apk"
fi

(
  cd "$PROJECT_ROOT"
  TMP_LOG="$(mktemp)"
  trap 'rm -f "$TMP_LOG"' EXIT
  set +e
  "$GRADLE_CMD" "${GRADLE_ARGS[@]}" --offline 2>&1 | tee "$TMP_LOG"
  OFFLINE_RC=${PIPESTATUS[0]}
  set -e
  if [[ "$OFFLINE_RC" -ne 0 ]]; then
    if grep -Eqi "No cached version of|available for offline mode|Could not resolve all|Could not download|Failed to resolve" "$TMP_LOG"; then
      echo "  [WARN] Offline dependency cache miss detected; retrying online..."
      "$GRADLE_CMD" "${GRADLE_ARGS[@]}"
    else
      echo "[ERR] Gradle offline build/verification failed (exit=${OFFLINE_RC})." >&2
      exit "$OFFLINE_RC"
    fi
  fi
)

# 4. Archive & verify
if [[ "$FORMAT" == "aab" ]]; then
  SEARCH_DIR="${PROJECT_ROOT}/app/build/outputs/bundle/${BUILD_TYPE}"
else
  SEARCH_DIR="${PROJECT_ROOT}/app/build/outputs/apk/${BUILD_TYPE}"
fi
ARTIFACT="$(ls -t "${SEARCH_DIR}"/*."${FORMAT}" 2>/dev/null | head -n1 || true)"
[[ -z "$ARTIFACT" || ! -f "$ARTIFACT" ]] && { echo "[ERR] No .${FORMAT} artifact found in ${SEARCH_DIR}" >&2; exit 1; }

mkdir -p "$DIST_DIR"
STAMP="$(date +%Y%m%d_%H%M)"
BASE_NAME="$(basename "$ARTIFACT")"
if [[ "$BUILD_TYPE" == "release" && "$BASE_NAME" == SoundCut_v* ]]; then
  DEST_PATH="${DIST_DIR}/${BASE_NAME}"
else
  DEST_PATH="${DIST_DIR}/SoundCut_${BUILD_TYPE}_${STAMP}.${FORMAT}"
fi
cp -f "$ARTIFACT" "$DEST_PATH"

if [[ "$BUILD_TYPE" == "release" && "$FORMAT" == "apk" ]]; then
  SIZE_BYTES="$(wc -c < "$DEST_PATH" | tr -d ' ')"
  if (( SIZE_BYTES > 4194304 )); then
    echo "[ERR] Release APK exceeded 4.0 MB size budget (${SIZE_BYTES} bytes)" >&2
    exit 1
  fi
fi

[[ "$FORMAT" == "apk" ]] && bash "$SIGN_SCRIPT" verify "$DEST_PATH"

SIZE_HUMAN="$(du -h "$DEST_PATH" | awk '{print $1}')"
SHA256="$(shasum -a 256 "$DEST_PATH" 2>/dev/null | awk '{print $1}' || sha256sum "$DEST_PATH" | awk '{print $1}')"

echo ""
echo "  [OK]   Dist Archive : ${DEST_PATH}"
echo "  [OK]   Size         : ${SIZE_HUMAN}"
echo "  [OK]   SHA-256      : ${SHA256}"

if [[ "$DO_INSTALL" -eq 1 && "$FORMAT" == "apk" ]]; then
  adb install -r "$DEST_PATH"
  PKG="${APP_ID:-com.soundcut.app}"
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "${PKG}/com.soundcut.app.MainActivity" >/dev/null 2>&1 || true
  echo "  [OK]   Installed and launched SoundCut!"
fi
