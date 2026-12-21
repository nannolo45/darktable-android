# SPDX-License-Identifier: GPL-3.0-or-later
# OpenEXR dependency.
NAME=libdeflate
VERSION=1.24
LICENSE=MIT
GIT_URL=https://github.com/ebiggers/libdeflate
GIT_COMMIT=96836d7d9d10e3e0d53e6edb54eb908514e336c4   # tag v1.24
DEPENDS=""
build() { dta_cmake -DLIBDEFLATE_BUILD_GZIP=OFF -DLIBDEFLATE_BUILD_STATIC_LIB=OFF -DLIBDEFLATE_BUILD_SHARED_LIB=ON; }
