#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Linux x86_64 reference build of the same darktable commit, with the same
# feature switches as the Android build (tools/build-engine-android.sh), for
# the render comparison in the emulator test. Ubuntu 24.04 system libraries.
# Then builds the engine bridge (engine/) and its test driver against
# darktable's own build tree, into <install prefix>/bridge-build (brief G0):
# libdtbridge.so and tests/dtb_test for engine/tests/run_tests.sh.
#
#   tools/build-engine-linux.sh <darktable source> <install prefix>
#   tools/build-engine-linux.sh --deps-only     (install the packages only)
set -euo pipefail
SUDO=""; [ "$(id -u)" = 0 ] || SUDO=sudo
if [ "${NO_APT:-0}" != 1 ]; then
  $SUDO apt-get update -qq
  $SUDO apt-get install -y -qq --no-install-recommends \
    build-essential cmake ninja-build pkgconf git perl xsltproc intltool gettext \
    libgtk-3-dev libxml2-dev liblensfun-dev libsqlite3-dev librsvg2-dev libpng-dev \
    libjpeg-dev libtiff-dev liblcms2-dev libjson-glib-dev libcurl4-openssl-dev \
    libarchive-dev libexiv2-dev libpugixml-dev libpotrace-dev zlib1g-dev >/dev/null
  # the bridge's test comparisons (engine/tests/compare.py)
  $SUDO apt-get install -y -qq --no-install-recommends python3-numpy python3-pil >/dev/null
fi
[ "${1:-}" = --deps-only ] && exit 0
DT_SRC="$(cd "${1:?usage: build-engine-linux.sh <darktable src> <prefix>}" && pwd)"
PREFIX="${2:?}"
BUILD="${DTA_WORK:-$PWD/_dta-work}/engine-build-linux"
# brief P10a: DTA_AI=1 builds darktable's AI subsystem (USE_AI) against the
# official prebuilt ONNX Runtime (tools/fetch-onnxruntime.sh). On by default since brief P10b (DTA_AI=0: without).
AI=(-DUSE_AI=OFF)
BRIDGE_AI=()
if [ "${DTA_AI:-1}" = 1 ]; then
  BUILD="$BUILD-ai"
  ORT_PLATFORM=linux-$(uname -m)   # brief P10f: x86_64 or aarch64 (the server engine for arm64)
  eval "$("$(dirname "$0")/fetch-onnxruntime.sh" "$ORT_PLATFORM" "${DTA_WORK:-$PWD/_dta-work}/onnxruntime-$ORT_PLATFORM" | grep '^ORT_')"
  AI=(-DUSE_AI=ON -DUSE_AI_DOWNLOAD=ON -DONNXRUNTIME_OFFLINE=ON
      -D_ORT_HEADER="$ORT_INCLUDE" -D_ORT_LIBRARY="$ORT_LIBRARY")
  BRIDGE_AI=(-DDTB_ORT_INCLUDE="$ORT_INCLUDE")
fi
OPTS=(
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX"
  -DBINARY_PACKAGE_BUILD=ON -DUSE_OPENMP=ON -DUSE_OPENCL=ON
  -DUSE_LUA=OFF "${AI[@]}" -DUSE_GMIC=OFF -DUSE_CAMERA_SUPPORT=OFF -DUSE_MAP=OFF
  -DBUILD_PRINT=OFF -DUSE_COLORD=OFF -DUSE_LIBSECRET=OFF -DUSE_KWALLET=OFF
  -DUSE_PORTMIDI=OFF -DUSE_SDL2=OFF -DUSE_WAYLAND=OFF -DUSE_UNITY=OFF
  -DUSE_GRAPHICSMAGICK=OFF -DUSE_IMAGEMAGICK=OFF -DUSE_OPENJPEG=OFF -DUSE_JXL=OFF
  -DUSE_WEBP=OFF -DUSE_AVIF=OFF -DUSE_HEIF=OFF -DUSE_OPENEXR=OFF -DUSE_ICU=OFF
  -DUSE_OPENCV=OFF -DUSE_MCP=OFF -DBUILD_CMSTEST=OFF -DBUILD_RS_IDENTIFY=OFF
  -DUSE_XMLLINT=OFF -DBUILD_TESTING=OFF -DUSE_LIBRAW=ON -DDONT_USE_INTERNAL_LIBRAW=OFF
  -DTESTBUILD_OPENCL_PROGRAMS=OFF
)
cmake -S "$DT_SRC" -B "$BUILD" -G Ninja "${OPTS[@]}"
cmake --build "$BUILD" -j "$(nproc)"
cmake --install "$BUILD" > /dev/null
"$PREFIX/bin/darktable-cli" --version | head -3

REPO="$(cd "$(dirname "$0")/.." && pwd)"
cmake -S "$REPO/engine" -B "$PREFIX/bridge-build" -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DDT_SOURCE_DIR="$DT_SRC" -DDT_BUILD_DIR="$BUILD" -DDT_INSTALL_PREFIX="$PREFIX" "${BRIDGE_AI[@]}"
cmake --build "$PREFIX/bridge-build" -j "$(nproc)"
ls -l "$PREFIX/bridge-build/libdtbridge.so" "$PREFIX/bridge-build/tests/dtb_test"
