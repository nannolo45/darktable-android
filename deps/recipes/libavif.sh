# SPDX-License-Identifier: GPL-3.0-or-later
# AVIF import and export (darktable USE_AVIF, find_package(libavif CONFIG)).
NAME=libavif
VERSION=1.3.0
LICENSE=BSD-2-Clause
GIT_URL=https://github.com/AOMediaCodec/libavif
GIT_COMMIT=1aadfad932c98c069a1204261b1856f81f3bc199   # tag v1.3.0
DEPENDS="aom"
build() {
  dta_cmake -DAVIF_CODEC_AOM=SYSTEM -DAVIF_LIBYUV=OFF -DAVIF_LIBSHARPYUV=OFF -DAVIF_LIBXML2=OFF \
    -DAVIF_JPEG=OFF -DAVIF_ZLIBPNG=OFF -DAVIF_BUILD_APPS=OFF -DAVIF_BUILD_TESTS=OFF \
    -DAVIF_BUILD_EXAMPLES=OFF
}
