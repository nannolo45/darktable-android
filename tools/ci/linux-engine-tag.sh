#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Brief P10f: the release tag of the Linux server engine (tools/pack-engine-linux.sh), as KEY=value lines:
#   LINUX_ENGINE_TAG  engine-linux-<darktable 8>-<12 hex of the darktable commit, the bridge sources and the
#                     Linux build and pack scripts>
#   DT_COMMIT         the pinned darktable commit
# Taken from the committed HEAD, like tools/ci/tags.sh.
set -euo pipefail
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
. "$REPO/tools/darktable-pin.sh"
DT=$DTA_DARKTABLE_COMMIT
H=$( {
  echo "$DT"
  for p in engine/CMakeLists.txt engine/include engine/src engine/tests/dtb_worker.c \
           tools/build-engine-linux.sh tools/fetch-onnxruntime.sh tools/pack-engine-linux.sh \
           tools/fetch-darktable.sh tools/darktable-pin.sh patches tools/apply-patches.sh; do
    echo "$p $(git -C "$REPO" rev-parse "HEAD:$p")"
  done
} | sha256sum | cut -c1-12)
echo "LINUX_ENGINE_TAG=engine-linux-${DT:0:8}-$H"
echo "DT_COMMIT=$DT"
