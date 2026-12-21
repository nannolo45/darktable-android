# SPDX-License-Identifier: GPL-3.0-or-later
# OpenEXR import and export (darktable USE_OPENEXR, find_package(OpenEXR CONFIG)).
# 3.3 line: 3.4 adds a required OpenJPH dependency.
NAME=openexr
VERSION=3.3.17
LICENSE=BSD-3-Clause
GIT_URL=https://github.com/AcademySoftwareFoundation/openexr
GIT_COMMIT=2cdbd334eb3ba03a4062315ab4ff33e3dbdc0efb   # tag v3.3.17
DEPENDS="imath libdeflate"
build() {
  dta_cmake -DBUILD_TESTING=OFF -DOPENEXR_BUILD_TOOLS=OFF -DOPENEXR_INSTALL_TOOLS=OFF \
    -DOPENEXR_BUILD_EXAMPLES=OFF -DOPENEXR_INSTALL_EXAMPLES=OFF -DBUILD_WEBSITE=OFF \
    -DOPENEXR_BUILD_PYTHON=OFF -DOPENEXR_FORCE_INTERNAL_IMATH=OFF -DOPENEXR_FORCE_INTERNAL_DEFLATE=OFF
}
