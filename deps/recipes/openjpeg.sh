# SPDX-License-Identifier: GPL-3.0-or-later
# JPEG 2000 import (darktable USE_OPENJPEG, find_package(OpenJPEG CONFIG)).
NAME=openjpeg
VERSION=2.5.4
LICENSE=BSD-2-Clause
GIT_URL=https://github.com/uclouvain/openjpeg
GIT_COMMIT=6c4a29b00211eb0430fa0e5e890f1ce5c80f409f   # tag v2.5.4
DEPENDS=""
build() { dta_cmake -DBUILD_CODEC=OFF -DBUILD_TESTING=OFF -DBUILD_STATIC_LIBS=OFF -DBUILD_DOC=OFF; }
