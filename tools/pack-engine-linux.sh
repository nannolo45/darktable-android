#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Brief P10f: pack the Linux engine (tools/build-engine-linux.sh with DTA_AI=1)
# as a relocatable tarball for servers (LightPhotoLibrary's NAS container):
#
#   engine-linux-<arch>/
#     bin/dtb-worker            start script: sets the library path, runs bin/dtb_worker
#     bin/dtb_worker            the worker program (engine/tests/dtb_worker.c)
#     lib/libdtbridge.so        the bridge
#     lib/darktable/            libdarktable.so, plugins/, libonnxruntime.so (ONNX Runtime, MIT)
#     lib/deps/                 every shared library these need, except the C library itself
#                               (glibc: libc, libm, libpthread, libdl, librt, ld-linux), so the
#                               tarball runs on any distribution with glibc >= the build's (2.39)
#     share/darktable/          darktable's data and OpenCL kernels
#     share/lensfun/            the lens database (darktable reads <datadir>/../lensfun when the
#                               system has none: iop/lens.cc)
#     VERSION.json, LICENSES/
#
#   tools/pack-engine-linux.sh <install prefix> <out dir> <tag>
#   writes <out dir>/engine-linux-<arch>.tar.gz, .sha256 and -report.txt
set -euo pipefail
PREFIX="$(cd "${1:?usage: pack-engine-linux.sh <prefix> <out dir> <tag>}" && pwd)"
OUT="${2:?}"; TAG="${3:?}"
REPO="$(cd "$(dirname "$0")/.." && pwd)"
ARCH=$(uname -m)
NAME=engine-linux-$ARCH
mkdir -p "$OUT"; OUT="$(cd "$OUT" && pwd)"
STAGE="$OUT/stage"; E="$STAGE/$NAME"
rm -rf "$STAGE"; mkdir -p "$E/bin" "$E/lib/deps" "$E/share" "$E/LICENSES"

cp -a "$PREFIX/lib/darktable" "$E/lib/"
cp -a "$PREFIX/share/darktable" "$E/share/"
rm -rf "$E/share/darktable/lua" "$E/share/darktable/examples" 2>/dev/null || true
cp -aL "$PREFIX/bridge-build/libdtbridge.so" "$E/lib/"
cp -aL "$PREFIX/bridge-build/dtb_worker" "$E/bin/"
if [ -d /usr/share/lensfun ]; then cp -a /usr/share/lensfun "$E/share/"; else echo "warning: no lensfun database" >&2; fi
[ -f "$E/lib/darktable/libonnxruntime.so" ] || { echo "no libonnxruntime.so in lib/darktable: build with DTA_AI=1" >&2; exit 1; }

# the shared libraries: everything ldd resolves outside the tree, but glibc
is_glibc() { case "$(basename "$1")" in ld-linux*|libc.so*|libm.so*|libpthread.so*|libdl.so*|librt.so*|libresolv.so*|libutil.so*|libmvec.so*|linux-vdso*) return 0 ;; esac; return 1; }
export LD_LIBRARY_PATH="$E/lib:$E/lib/darktable:$E/lib/deps"
for round in 1 2 3; do
  find "$E/bin" "$E/lib" -type f \( -name '*.so*' -o -perm -u+x \) | while read -r f; do
    file -b "$f" | grep -q ELF || continue
    { ldd "$f" 2>/dev/null || true; } | awk '/=> \//{print $3}' | while read -r l; do
      is_glibc "$l" && continue
      case "$l" in "$E"/*) continue ;; esac
      b=$(basename "$l")
      [ -e "$E/lib/deps/$b" ] || [ -e "$E/lib/$b" ] || [ -e "$E/lib/darktable/$b" ] || cp -L "$l" "$E/lib/deps/$b"
    done
  done
done
missing=$(find "$E/bin" "$E/lib" -type f -name '*.so*' -o -type f -path '*/bin/*' | while read -r f; do
  file -b "$f" | grep -q ELF || continue; { ldd "$f" 2>/dev/null || true; } | { grep 'not found' || true; } | sed "s|^|$(basename "$f"): |"; done | sort -u)
[ -z "$missing" ] || { echo "unresolved libraries:"; echo "$missing"; exit 1; }
strip --strip-unneeded "$E/bin/dtb_worker" "$E/lib/libdtbridge.so" 2>/dev/null || true

cat > "$E/bin/dtb-worker" <<'SH'
#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# darktable's engine as a worker (dtb_worker). The tree is relocatable: everything is found from here.
HERE=$(cd "$(dirname "$0")/.." && pwd)
export LD_LIBRARY_PATH="$HERE/lib:$HERE/lib/darktable:$HERE/lib/deps${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
# no system GIO modules or GTK settings of another GLib version
export GIO_MODULE_DIR="$HERE/lib/gio-modules"
export GSETTINGS_BACKEND=memory
exec "$HERE/bin/dtb_worker" --root "$HERE" "$@"
SH
chmod +x "$E/bin/dtb-worker"

DT_VERSION=$("$PREFIX/bin/darktable-cli" --version 2>/dev/null | head -1 | sed 's/^this is //; s/ .*//' || true)
. "$REPO/tools/darktable-pin.sh"
ORT_V=$(cat "${DTA_WORK:-$PWD/_dta-work}/onnxruntime-linux-$ARCH/VERSION" 2>/dev/null || echo unknown)
GLIBC=$(ldd --version 2>/dev/null | awk "NR==1{print \$NF}") || GLIBC=unknown
cat > "$E/VERSION.json" <<J
{"tag": "$TAG", "arch": "$ARCH", "darktable_commit": "$DTA_DARKTABLE_COMMIT", "darktable_version": "$DT_VERSION",
 "bridge_commit": "$(git -C "$REPO" rev-parse HEAD)", "onnxruntime": "$ORT_V", "glibc_min": "$GLIBC",
 "worker": "bin/dtb-worker", "built": "$(date -u +%Y-%m-%dT%H:%M:%SZ)"}
J
cp "$REPO/LICENSE" "$E/LICENSES/GPL-3.0-or-later.txt" 2>/dev/null || true
printf '%s\n' "darktable (GPL-3.0-or-later), the bridge (GPL-3.0-or-later), ONNX Runtime $ORT_V (MIT, Microsoft)," \
  "and the libraries in lib/deps under their own licences (their Ubuntu packages; see /usr/share/doc/<package>/copyright)." \
  > "$E/LICENSES/README.txt"

tar -C "$STAGE" -czf "$OUT/$NAME.tar.gz" "$NAME"
(cd "$OUT" && sha256sum "$NAME.tar.gz" > "$NAME.tar.gz.sha256")
{
  echo "tag	$TAG"; echo "arch	$ARCH"; echo "glibc_min	$GLIBC"
  echo "tree_bytes	$(du -sb "$E" | cut -f1)"
  echo "archive_bytes	$(stat -c %s "$OUT/$NAME.tar.gz")"
  echo "sha256	$(cut -d' ' -f1 "$OUT/$NAME.tar.gz.sha256")"
  for d in lib/deps lib/darktable share/darktable share/lensfun; do printf '%s_bytes\t%s\n' "${d//\//_}" "$(du -sb "$E/$d" | cut -f1)"; done
  echo "deps	$(ls "$E/lib/deps" | wc -l)"
} | tee "$OUT/$NAME-report.txt"
