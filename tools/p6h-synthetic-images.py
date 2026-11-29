#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Brief P6h: two synthetic test pictures (no personal photos, no download), 16-bit PNG:

  chart: darktable's "Xrite/Calibrite ColorChecker 24 post-2014" (the reference Lab values and patch positions are
         read from the pinned darktable source, src/common/colorchecker.h) drawn on a mid-grey ground under a warm
         cast, so that color calibration's colour checker has a white balance and a matrix to find. The chart's
         guide frame (the four corners desktop's box is put on) is the rectangle printed with --corners.
  negative: an inverted scan for negadoctor: an orange film base (unexposed border, D min) around a frame whose
         density grows with the scene's lightness (a grey ramp and three colour bars), as a colour negative.

  p6h-synthetic-images.py <darktable source> <outdir>
Writes <outdir>/p6h_chart.png, <outdir>/p6h_negative.png and prints the chart's corners (fractions of the picture,
top left, top right, bottom right, bottom left) on one line: "corners x0 y0 x1 y1 x2 y2 x3 y3".
"""
import os
import re
import struct
import sys
import zlib

W, H = 1200, 800


def png16(path, w, h, px):
    """px: function (x, y) -> (r, g, b) in 0..1 (display-referred sRGB); 16-bit RGB PNG without dependencies."""
    raw = bytearray()
    for y in range(h):
        raw.append(0)
        for x in range(w):
            for v in px(x, y):
                raw += struct.pack(">H", max(0, min(65535, int(round(v * 65535)))))

    def chunk(t, d):
        c = struct.pack(">I", len(d)) + t + d
        return c + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 16, 2, 0, 0, 0))
    data += chunk(b"IDAT", zlib.compress(bytes(raw), 6)) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(data)


def srgb_encode(v):
    v = max(0.0, v)
    return 12.92 * v if v <= 0.0031308 else 1.055 * v ** (1 / 2.4) - 0.055


def lab_to_linear_srgb(L, a, b):
    # Lab (D50) -> XYZ (D50) -> Bradford to D65 -> linear sRGB
    fy = (L + 16) / 116
    fx, fz = fy + a / 500, fy - b / 200
    e = 6 / 29

    def finv(t):
        return t ** 3 if t > e else 3 * e * e * (t - 4 / 29)

    X, Y, Z = 0.96422 * finv(fx), finv(fy), 0.82521 * finv(fz)
    M = ((0.9555766, -0.0230393, 0.0631636), (-0.0282895, 1.0099416, 0.0210077), (0.0122982, -0.0204830, 1.3299098))
    X, Y, Z = (M[i][0] * X + M[i][1] * Y + M[i][2] * Z for i in range(3))
    R = 3.2404542 * X - 1.5371385 * Y - 0.4985314 * Z
    G = -0.9692660 * X + 1.8760108 * Y + 0.0415560 * Z
    B = 0.0556434 * X - 0.2040259 * Y + 1.0572252 * Z
    return R, G, B


def checker_2014(src):
    """the chart's ratio, radius and patches (name, Lab, x, y) from colorchecker.h"""
    text = open(os.path.join(src, "src/common/colorchecker.h"), encoding="utf-8").read()
    i = text.index("dt_color_checker_t xrite_24_2014")
    j = text.index("};", i)
    block = text[i:j]
    def num(field):
        # a C float expression of numbers and one division ("2.f / 3.f")
        e = re.search(r"\.%s\s*=\s*([^,]+)," % field, block).group(1).replace("f", "")
        parts = [float(t) for t in e.split("/")]
        return parts[0] / parts[1] if len(parts) == 2 else parts[0]

    ratio = num("ratio")
    radius = num("radius")
    pat = re.findall(r'\{\s*"(\w+)",\s*\{\s*([-0-9.]+),\s*([-0-9.]+),\s*([-0-9.]+)\s*\},\s*\{\s*([-0-9.]+),\s*([-0-9.]+)\s*\}\s*\}', block)
    patches = [(n, float(L), float(a), float(b), float(x), float(y)) for n, L, a, b, x, y in pat]
    if len(patches) != 24:
        sys.exit("p6h-synthetic-images: %d patches read, 24 expected" % len(patches))
    return ratio, radius, patches


def chart(src, out):
    ratio, radius, patches = checker_2014(src)
    bw = 800.0
    bh = bw * ratio  # ratio: the guide frame's height / width (rx, ry below give square patches)
    x0, y0 = (W - bw) / 2, (H - bh) / 2
    rx = radius * (1 + ratio * ratio) ** 0.5  # the patch's half size in the chart's units (as channelmixerrgb.c)
    ry = rx / ratio
    cast = (1.12, 1.0, 0.82)  # a warm light: something to correct
    ground = srgb_encode(0.18 * 0.6)
    rects = []
    for n, L, a, b, x, y in patches:
        rgb = lab_to_linear_srgb(L, a, b)
        col = tuple(srgb_encode(rgb[c] * cast[c] * 0.8) for c in range(3))
        rects.append((x0 + (x - rx) * bw, y0 + (y - ry) * bh, x0 + (x + rx) * bw, y0 + (y + ry) * bh, col))

    def px(x, y):
        for (a0, b0, a1, b1, col) in rects:
            if a0 <= x < a1 and b0 <= y < b1:
                return col
        return (ground, ground, ground)

    png16(os.path.join(out, "p6h_chart.png"), W, H, px)
    c = [x0 / W, y0 / H, (x0 + bw) / W, y0 / H, (x0 + bw) / W, (y0 + bh) / H, x0 / W, (y0 + bh) / H]
    return c


def negative(out):
    base = (0.92, 0.55, 0.32)  # orange mask (linear transmittance of the unexposed film)
    m = 60  # unexposed border

    def scene(x, y):
        u, v = (x - m) / (W - 2 * m), (y - m) / (H - 2 * m)
        if v < 0.5:
            g = 0.02 + 0.9 * u
            return (g, g, g)
        bars = ((0.6, 0.15, 0.1), (0.15, 0.5, 0.12), (0.1, 0.18, 0.6))
        return tuple(c * (0.3 + 0.7 * u) for c in bars[min(2, int((v - 0.5) * 6))])

    gamma = (0.62, 0.66, 0.70)  # densities per channel of a colour negative

    def px(x, y):
        if x < m or y < m or x >= W - m or y >= H - m:
            return tuple(srgb_encode(b) for b in base)
        s = scene(x, y)
        return tuple(srgb_encode(base[c] * 10 ** (-gamma[c] * 3.0 * s[c] ** 0.8)) for c in range(3))

    png16(os.path.join(out, "p6h_negative.png"), W, H, px)


def main():
    if len(sys.argv) != 3:
        sys.exit("usage: p6h-synthetic-images.py <darktable source> <outdir>")
    os.makedirs(sys.argv[2], exist_ok=True)
    c = chart(sys.argv[1], sys.argv[2])
    negative(sys.argv[2])
    print("corners " + " ".join("%.6f" % v for v in c))


if __name__ == "__main__":
    main()
