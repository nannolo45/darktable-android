# SPDX-License-Identifier: GPL-3.0-or-later
# libjxl dependency.
NAME=brotli
VERSION=1.2.0
LICENSE=MIT
GIT_URL=https://github.com/google/brotli
GIT_COMMIT=028fb5a23661f123017c060daa546b55cf4bde29   # tag v1.2.0
DEPENDS=""
build() { dta_cmake -DBROTLI_DISABLE_TESTS=ON -DBROTLI_BUILD_TOOLS=OFF -DBUILD_TESTING=OFF; }
