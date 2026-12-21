# SPDX-License-Identifier: GPL-3.0-or-later
# AV1 codec for libavif (AVIF import and export) and libheif (AVIF in HEIF).
# x86_64 (emulator only) builds the generic C code: no nasm needed.
NAME=aom
VERSION=3.13.1
LICENSE=BSD-2-Clause
URL=https://storage.googleapis.com/aom-releases/libaom-$VERSION.tar.gz
SHA256=19e45a5a7192d690565229983dad900e76b513a02306c12053fb9a262cbeca7d
DEPENDS=""
build() {
  local cpu=generic
  [ "$DTA_ABI" = arm64-v8a ] && cpu=arm64
  dta_cmake -DAOM_TARGET_CPU=$cpu -DENABLE_DOCS=0 -DENABLE_EXAMPLES=0 -DENABLE_TESTS=0 \
    -DENABLE_TESTDATA=0 -DENABLE_TOOLS=0 -DCONFIG_AV1_HIGHBITDEPTH=1
}
