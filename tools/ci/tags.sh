#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Print the release tags used by the workflows, as KEY=value lines:
#   DEPS_TAG    deps-<12 hex of the git tree of deps/>   (sysroot archives)
#   ENGINE_TAG  engine-<darktable 8>-<12 hex of deps/, the bridge sources and
#               the engine build scripts and patches/ (list below)
#   APP_TAG     g0-app-<12 hex of the commit>                (test APKs, brief G0)
#   DT_COMMIT   the darktable commit pinned by the upstream/darktable submodule
# The trees are taken from the committed HEAD, so the tag says exactly which
# recipes a release file was built from.
set -euo pipefail
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
. "$REPO/tools/darktable-pin.sh"
DT=$DTA_DARKTABLE_COMMIT
D=$(git -C "$REPO" rev-parse HEAD:deps)
# Everything the engine archive is built from: deps/, the darktable commit,
# the bridge sources (brief G0) and the engine build scripts. Test scripts
# are left out on purpose, so changing a test does not rebuild the engine.
E=$( {
  echo "$D $DT"
  for p in engine/CMakeLists.txt engine/include engine/src \
           tools/build-engine-android.sh tools/engine-load-order.sh tools/fetch-onnxruntime.sh \
           tools/fetch-darktable.sh tools/darktable-pin.sh tools/android-compat \
           patches tools/apply-patches.sh; do
    echo "$p $(git -C "$REPO" rev-parse "HEAD:$p")"
  done
} | sha256sum | cut -c1-12)
echo "DEPS_TAG=deps-${D:0:12}"
# brief P10a: an engine built with darktable's AI (DTA_AI=1) is another release file set; brief P10b: AI is the
# default, an engine without it (DTA_AI=0) is the one with a suffix
AI_SUFFIX=""; [ "${DTA_AI:-1}" = 0 ] && AI_SUFFIX="-noai"
echo "ENGINE_TAG=engine-${DT:0:8}-$E$AI_SUFFIX"
echo "APP_TAG=g0-app-$(git -C "$REPO" rev-parse HEAD | cut -c1-12)"
echo "DT_COMMIT=$DT"
