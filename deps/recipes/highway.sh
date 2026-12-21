# SPDX-License-Identifier: GPL-3.0-or-later
# libjxl dependency (SIMD dispatch).
NAME=highway
VERSION=1.3.0
LICENSE="Apache-2.0 OR BSD-3-Clause"
GIT_URL=https://github.com/google/highway
GIT_COMMIT=ac0d5d297b13ab1b89f48484fc7911082d76a93f   # tag 1.3.0
DEPENDS=""
build() {
  dta_cmake -DHWY_ENABLE_TESTS=OFF -DHWY_ENABLE_EXAMPLES=OFF -DHWY_ENABLE_CONTRIB=OFF \
    -DHWY_ENABLE_INSTALL=ON -DBUILD_TESTING=OFF
}
