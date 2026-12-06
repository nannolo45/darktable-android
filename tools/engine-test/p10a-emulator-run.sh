#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Brief P10a: run dtb_ai_bench (darktable's AI features through the bridge) on
# a connected emulator or device and pull its outputs (workflow p10a-ai).
#
#   tools/engine-test/p10a-emulator-run.sh <engine-x86_64.tar.gz> <folder of .dtmodel> <raw> <xmp> <out dir>
set -uo pipefail
ARCHIVE="${1:?}"; MODELS="${2:?}"; RAW="${3:?}"; XMP="${4:?}"; OUT="${5:?}"
D=/data/local/tmp/p10a
mkdir -p "$OUT"
adb wait-for-device
{
  echo "sdk: $(adb shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "abi: $(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
  echo "cores: $(adb shell nproc | tr -d '\r')"
  adb shell cat /proc/meminfo | head -3 | tr -d '\r'
} | tee "$OUT/device.txt"
adb shell "rm -rf $D && mkdir -p $D/models $D/img"
adb push "$ARCHIVE" "$D/engine.tar.gz" > /dev/null
adb shell "cd $D && tar -xzf engine.tar.gz && rm engine.tar.gz"
ROOT=$(adb shell "ls -d $D/engine-*" | tr -d '\r' | head -1)
for f in "$MODELS"/*.dtmodel; do adb push "$f" "$D/models/" > /dev/null; done
adb push "$RAW" "$D/img/" > /dev/null
adb push "$XMP" "$D/img/" > /dev/null
R="$D/img/$(basename "$RAW")"; X="$D/img/$(basename "$XMP")"
adb shell "ls -la $ROOT/bin $ROOT/lib/darktable/libonnxruntime.so" 2>&1 | tr -d '\r' | tee "$OUT/files.txt"
t0=$(date +%s)
adb shell "cd $D && LD_LIBRARY_PATH=$ROOT/lib:$ROOT/lib/darktable $ROOT/bin/dtb_ai_bench $ROOT $D/work $D/models $D/out $R $X" \
  2>&1 | tr -d '\r' > "$OUT/bench.log"
echo "seconds $(( $(date +%s) - t0 ))" | tee -a "$OUT/device.txt"
mkdir -p "$OUT/out"
for f in $(adb shell "ls $D/out" | tr -d '\r'); do adb pull "$D/out/$f" "$OUT/out/$f" > /dev/null; done
adb logcat -d -t 300 > "$OUT/logcat-tail.txt" 2>/dev/null || true
grep -E '^(FAIL|RESULT exit)' "$OUT/bench.log"
grep -q '^RESULT exit 0' "$OUT/bench.log"
