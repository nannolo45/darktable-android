#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Brief P10a: put the official, prebuilt ONNX Runtime (Microsoft, MIT licence)
# for one platform in <dest>, as include/ (the C API headers) and
# lib/libonnxruntime.so. Both packages come from Maven Central, checked
# against the SHA-256 written below (the GitHub release files of
# microsoft/onnxruntime are not reachable from every build workspace, and
# darktable's FindONNXRuntime.cmake has no Android package):
#   android-arm64-v8a, android-x86_64   onnxruntime-android-<v>.aar
#                                       (jni/<abi>/libonnxruntime.so, headers/)
#   linux-x86_64                        onnxruntime-<v>.jar (the Java package:
#                                       ai/onnxruntime/native/linux-x64/) and the
#                                       headers of the .aar (same C API)
# darktable is then pointed at <dest> with the cache variables _ORT_HEADER and
# _ORT_LIBRARY (FindONNXRuntime.cmake keeps cache values that exist on disk),
# so no file in the darktable source tree is added or changed.
#
#   tools/fetch-onnxruntime.sh <platform> <dest>
#   prints: ORT_INCLUDE=<dir> and ORT_LIBRARY=<file>
set -euo pipefail
PLATFORM="${1:?usage: fetch-onnxruntime.sh <android-arm64-v8a|android-x86_64|linux-x86_64> <dest>}"
DEST="${2:?}"
V=1.24.3     # darktable's FindONNXRuntime.cmake defaults to 1.24.4, which has no Android package
M=https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime
AAR_SHA=67397e4a970e75617f765d2015ceaf911917e1d822276cfb5792744e8085cbce
JAR_SHA=ca7664d1bec1527606629cdae0803beb124ef47cadd90e2f0201b092141ec107
DL="${DTA_DL:-${DTA_WORK:-/tmp}/dl}"
mkdir -p "$DL" "$DEST"
DEST="$(cd "$DEST" && pwd)"

get() {   # url file sha
  local url="$1" f="$DL/$2" sha="$3" i
  if [ ! -s "$f" ] || ! echo "$sha  $f" | sha256sum -c --status; then
    for i in 1 2 3 4 5; do
      curl -fsSL --retry 3 --retry-delay 5 -o "$f.part" "$url" && break
      echo "download attempt $i of $url failed" >&2; sleep $((i * 5))
    done
    mv "$f.part" "$f"
  fi
  echo "$sha  $f" | sha256sum -c --status || { echo "checksum mismatch: $f" >&2; exit 1; }
  echo "$f"
}

AAR=$(get "$M/onnxruntime-android/$V/onnxruntime-android-$V.aar" "onnxruntime-android-$V.aar" "$AAR_SHA")
rm -rf "$DEST/include" "$DEST/lib"; mkdir -p "$DEST/include" "$DEST/lib"
unzip -q -j -o "$AAR" 'headers/*' -d "$DEST/include"
case "$PLATFORM" in
  android-arm64-v8a|android-x86_64)
    unzip -q -j -o "$AAR" "jni/${PLATFORM#android-}/libonnxruntime.so" -d "$DEST/lib" ;;
  linux-x86_64)
    JAR=$(get "$M/onnxruntime/$V/onnxruntime-$V.jar" "onnxruntime-$V.jar" "$JAR_SHA")
    unzip -q -j -o "$JAR" 'ai/onnxruntime/native/linux-x64/libonnxruntime.so' -d "$DEST/lib" ;;
  *) echo "unknown platform $PLATFORM" >&2; exit 1 ;;
esac
echo "$V" > "$DEST/VERSION"
echo "ORT_INCLUDE=$DEST/include"
echo "ORT_LIBRARY=$DEST/lib/libonnxruntime.so"
