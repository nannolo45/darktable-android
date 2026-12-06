#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Brief P10a: download darktable's four default AI models (.dtmodel archives)
# from the darktable-ai repository's release, checked against the SHA-256 that
# release's versions.json lists (committed in
# docs/experiments/P10a-results/darktable-ai-versions-nightly-5.7.0.json).
#
#   tools/p10a-fetch-models.sh <dir>
set -euo pipefail
DEST="${1:?usage: p10a-fetch-models.sh <dir>}"
REL=https://github.com/darktable-org/darktable-ai/releases/download/nightly-5.7.0
mkdir -p "$DEST"
while read -r id sha; do
  f="$DEST/$id.dtmodel"
  if [ ! -s "$f" ] || ! echo "$sha  $f" | sha256sum -c --status; then
    for i in 1 2 3 4; do curl -fsSL --retry 3 --retry-delay 5 -o "$f.part" "$REL/$id.dtmodel" && break; sleep $((i * 10)); done
    mv "$f.part" "$f"
  fi
  echo "$sha  $f" | sha256sum -c --status || { echo "checksum mismatch: $f" >&2; exit 1; }
  echo "$id $(stat -c %s "$f")"
done <<'LIST'
mask-object-sam21-small cc06374f8aa59956e1677b71aa735ffb4d6cc99be744e0833012bdf98dad44ea
denoise-nind e5de1f541a3b429599444e4b99b505bd984f44d7cb9ed1e23d1187bd910eb988
rawdenoise-nind 445e009ba9664ff65cf9d57f44a2a93272c6fcf3b876498b50c8bddc432940e8
upscale-realplksr 175898960bfe32bb0b6d9f44aee031ef55457d5b28a66f9e33849c25e838e06e
LIST
