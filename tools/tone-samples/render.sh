#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Brief P13b-3: render one raw as a pixel workflow starts it (new photo, no
# edit, that workflow's auto-applied defaults only) to an sRGB JPEG, through
# the bridge of a Linux engine build (tools/build-engine-linux.sh).
#
#   tools/tone-samples/render.sh <darktable prefix> <raw> <workflow> <long edge px> <out.jpg> [<jpeg quality, 85>]
#
# <darktable prefix> is the install prefix given to build-engine-linux.sh (it
# holds bridge-build/libdtbridge.so). <workflow> is a PixelWorkflow value
# ("scene-referred (sigmoid)", ..., "none"). The raw is copied to a temporary
# folder first, so no sidecar next to it is read and nothing is written beside
# it. "scene-referred (spektrafilm)" needs spektrafilm's data pack: set
# XDG_DATA_HOME to a folder made by schema/extractor/fetch_spektrafilm_pack.py.
# The log of the run (modules in the default edit) goes to <out.jpg>.log.
set -euo pipefail
PREFIX="$(cd "${1:?usage: render.sh <prefix> <raw> <workflow> <long edge> <out.jpg> [quality]}" && pwd)"
RAW="${2:?}"; WORKFLOW="${3:?}"; EDGE="${4:?}"; OUT="${5:?}"; QUALITY="${6:-85}"
HERE="$(cd "$(dirname "$0")" && pwd)"
BIN="$PREFIX/bridge-build/dtb_tone_render"
if [ ! -x "$BIN" ] || [ "$HERE/dtb_tone_render.c" -nt "$BIN" ]; then
  cc -O2 -Wall -o "$BIN" "$HERE/dtb_tone_render.c" -I "$HERE/../../engine/include" \
    -L "$PREFIX/bridge-build" -ldtbridge \
    -Wl,-rpath,"$PREFIX/bridge-build" -Wl,-rpath,"$PREFIX/lib/darktable" -Wl,-rpath-link,"$PREFIX/lib/darktable"
fi
W="$(mktemp -d)"
trap 'rm -rf "$W"' EXIT
mkdir "$W/in"
cp "$RAW" "$W/in/"
"$BIN" "$PREFIX" "$W/work" "$W/in/$(basename "$RAW")" "$WORKFLOW" "$EDGE" "$QUALITY" "$OUT" > "$OUT.log" 2>&1 \
  || { tail -n 20 "$OUT.log" >&2; exit 1; }
ls -l "$OUT"
