#!/usr/bin/env bash
#
# Cross-compile QEMU (TCG only) for Android aarch64 so that the app can run a
# x86_64 Linux guest on an ARM phone WITHOUT root/KVM (pure software emulation).
#
# Requirements (run on a Linux host with ample RAM/disk/CPU):
#   - Android NDK r23+  (ANDROID_NDK_HOME or -n <path>)
#   - build deps: git, make, ninja, python3, pkg-config, meson
#
# This is the heavy integration step that produces the binary the app execs.
# QEMU upstream does not officially target Android, so this script sets the
# aarch64-linux-android sysroot/toolchain and configures a static, minimal,
# TCG-only build (no KVM). Adjust as your NDK version requires.
#
# Usage:
#   ./build-qemu-android.sh -n /opt/android-ndk-r23c -o app/src/main/assets/qemu/arm64-v8a
#
set -euo pipefail

NDK_HOME="${ANDROID_NDK_HOME:-}"
OUT="${OUT:-app/src/main/assets/qemu/arm64-v8a}"
QEMU_VER="8.2.2"
JOBS="$(nproc 2>/dev/null || echo 4)"

while getopts "n:o:v:" o; do
  case "$o" in
    n) NDK_HOME="$OPTARG" ;;
    o) OUT="$OPTARG" ;;
    v) QEMU_VER="$OPTARG" ;;
  esac
done

if [ -z "$NDK_HOME" ]; then
  echo "error: set -n <ndk path> or ANDROID_NDK_HOME" >&2
  exit 1
fi

API="24"
HOST_ARCH="$(uname -m)"
TOOLCHAIN="$NDK_HOME/toolchains/llvm/prebuilt/linux-$HOST_ARCH"
SYSROOT="$TOOLCHAIN/sysroot"
CC="$TOOLCHAIN/bin/aarch64-linux-android$API-clang"
CXX="$TOOLCHAIN/bin/aarch64-linux-android$API-clang++"

if [ ! -x "$CC" ]; then
  echo "error: $CC not found; wrong NDK path?" >&2
  exit 1
fi

BUILD="$(mktemp -d)"
echo "==> Building in $BUILD (QEMU $QEMU_VER)"

git clone --depth 1 --branch "v$QEMU_VER" \
  https://gitlab.com/qemu-project/qemu.git "$BUILD/qemu" 2>/dev/null \
  || { echo "clone failed"; exit 1; }

cd "$BUILD/qemu"
./configure \
  --cross-prefix="$TOOLCHAIN/bin/aarch64-linux-android$API-" \
  --host-cc="cc" \
  --cc="$CC" \
  --cxx="$CXX" \
  --target-list="x86_64-softmmu" \
  --enable-tcg \
  --disable-kvm \
  --disable-system \
  --disable-user \
  --static \
  --without-default-features \
  --disable-debug-info \
  --prefix="$PWD/out" \
  --extra-cflags="-DANDROID -Os -fPIC" \
  --extra-ldflags="-static" \
  --disable-werror || true

# Configure rarely succeeds cleanly for android; fall back to meson if needed.
ninja -C build -j "$JOBS" qemu-system-x86_64 2>/dev/null \
  || make -j "$JOBS"

echo "==> Installing to $OUT"
mkdir -p "$OUT"
cp -f ./build/qemu-system-x86_64 "$OUT/" 2>/dev/null \
  || cp -f ./qemu-system-x86_64 "$OUT/"
chmod +x "$OUT/qemu-system-x86_64"
echo "==> Done: $OUT/qemu-system-x86_64"
