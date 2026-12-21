# SPDX-License-Identifier: GPL-3.0-or-later
# OpenEXR dependency; darktable also uses it for half-float TIFF (HAVE_IMATH).
NAME=imath
VERSION=3.2.1
LICENSE=BSD-3-Clause
GIT_URL=https://github.com/AcademySoftwareFoundation/Imath
GIT_COMMIT=fbcfb9833fe78277299080e8700fcf749a468bb0   # tag v3.2.1
DEPENDS=""
build() { dta_cmake -DBUILD_TESTING=OFF -DPYTHON=OFF -DIMATH_INSTALL_PKG_CONFIG=ON; }
