#!/usr/bin/env bash
set -euo pipefail

# Fetches llama.cpp into third_party/llama.cpp for FolioScan's NDK 27 JNI bridge.
# Default REF is pinned to a verified commit supporting standalone LLAMA_BUILD_MTMD=ON
# and PaddleOCR-VL multimodal projection (tools/mtmd/models/paddleocr.cpp).
# Usage:
#   ./scripts/fetch_llama_cpp.sh
#   ./scripts/fetch_llama_cpp.sh --tag <commit-or-tag>

REPO_URL="${LLAMA_CPP_REPO:-https://github.com/ggml-org/llama.cpp.git}"
DEFAULT_REF="6a72ead8115d17ffe8d37bd32d49cd1135548f96"
REF="${LLAMA_CPP_REF:-$DEFAULT_REF}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag|--ref)
      REF="${2:-}"
      if [[ -z "$REF" ]]; then
        echo "Error: --tag requires a branch, tag, or commit SHA." >&2
        exit 1
      fi
      shift 2
      ;;
    -h|--help)
      echo "Usage: $0 [--tag <ref>]"
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
  esac
done

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
TARGET_DIR="$ROOT_DIR/third_party/llama.cpp"

mkdir -p "$ROOT_DIR/third_party"

if [[ -d "$TARGET_DIR/.git" ]]; then
  CURRENT_HEAD="$(git -C "$TARGET_DIR" rev-parse HEAD 2>/dev/null || true)"
  if [[ "$CURRENT_HEAD" == "$REF" ]]; then
    echo "llama.cpp already checked out at pinned ref $REF ($TARGET_DIR)."
  else
    echo "Updating existing llama.cpp checkout at $TARGET_DIR (ref: $REF)..."
    git -C "$TARGET_DIR" remote set-url origin "$REPO_URL"
    git -C "$TARGET_DIR" fetch --depth 1 origin "$REF"
    git -C "$TARGET_DIR" checkout --detach FETCH_HEAD
  fi
else
  echo "Fetching llama.cpp ($REF) into $TARGET_DIR..."
  rm -rf "$TARGET_DIR"
  mkdir -p "$TARGET_DIR"
  git -C "$TARGET_DIR" init -q
  git -C "$TARGET_DIR" remote add origin "$REPO_URL"
  git -C "$TARGET_DIR" fetch --depth 1 origin "$REF"
  git -C "$TARGET_DIR" checkout -q --detach FETCH_HEAD
fi

echo
echo "llama.cpp ready at: $TARGET_DIR"
echo "Commit: $(git -C "$TARGET_DIR" rev-parse HEAD)"

if [[ -n "${ANDROID_HOME:-}" && -d "${ANDROID_HOME}/ndk" ]]; then
  echo "Detected Android NDK(s) under ${ANDROID_HOME}/ndk:"
  ls -1 "${ANDROID_HOME}/ndk"
elif [[ -d "$HOME/Android/Sdk/ndk" ]]; then
  echo "Detected Android NDK(s) under $HOME/Android/Sdk/ndk:"
  ls -1 "$HOME/Android/Sdk/ndk"
else
  echo "Note: Install Android NDK 27 + CMake 3.22.1 via Android SDK Manager to compile libfolioscan_llama.so."
fi

echo "CMakeLists.txt automatically links third_party/llama.cpp on the next Gradle build."
