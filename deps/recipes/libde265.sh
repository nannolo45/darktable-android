# SPDX-License-Identifier: GPL-3.0-or-later
# HEVC decoder for libheif (HEIF/HEIC import).
NAME=libde265
VERSION=1.0.16
LICENSE=LGPL-3.0-or-later
GIT_URL=https://github.com/strukturag/libde265
GIT_COMMIT=7ba65889d3d6d8a0d99b5360b028243ba843be3a   # tag v1.0.16
DEPENDS=""
build() { dta_cmake -DENABLE_SDL=OFF -DENABLE_DECODER=OFF -DENABLE_ENCODER=OFF; }
