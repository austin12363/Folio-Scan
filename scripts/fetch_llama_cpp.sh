#!/usr/bin/env bash
set -euo pipefail

# Fetches llama.cpp into third_party/llama.cpp for FolioScan's NDK 27 JNI bridge.
# Usage:
#   ./scripts/fetch_llama_cpp.sh
#   ./scripts/fetch_llama_cpp.sh --tag b5400

REPO_URL="${LLAMA_CPP_REPO:-https://github.com/ggml-org/llama.cpp.git}"
REF="${LLAMA_CPP_REF:-master}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag|--ref)
      REF="${2:-}"
      if [[ -z "$REF" ]]; then
        echo "Error: --tag requires a branch or tag name." >&2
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
  echo "Updating existing llama.cpp checkout at $TARGET_DIR (ref: $REF)..."
  git -C "$TARGET_DIR" fetch --depth 1 origin "$REF"
  git -C "$TARGET_DIR" checkout FETCH_HEAD
else
  echo "Cloning llama.cpp ($REF) into $TARGET_DIR..."
  git clone --depth 1 --branch "$REF" "$REPO_URL" "$TARGET_DIR"
fi

echo
echo "llama.cpp ready at: $TARGET_DIR"
echo "Commit: $(git -C "$TARGET_DIR" rev-parse --short HEAD)"

if [[ -n "${ANDROID_HOME:-}" && -d "${ANDROID_HOME}/ndk" ]]; then
  echo "Detected Android NDK(s) under ${ANDROID_HOME}/ndk:"
  ls -1 "${ANDROID_HOME}/ndk"
elif [[ -d "$HOME/Android/Sdk/ndk" ]]; then
  echo "Detected Android NDK(s) under $HOME/Android/Sdk/ndk:"
  ls -1 "$HOME/Android/Sdk/ndk"
else
  echo "Note: Install Android NDK 27 + CMake via Android SDK Manager to compile libfolioscan_llama.so."
fi

echo "CMakeLists.txt automatically links third_party/llama.cpp on the next Gradle build."
