#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P10a: compare the outputs of two dtb_ai_bench runs (for example the
Linux test build and the Android emulator): object masks (PGM, 8 bit) by
intersection over union at 0.5 and by the mean absolute difference, pictures
(PPM) and raw crops (PGM, 16 bit) by PSNR. Prints a Markdown table; exit
status 1 if a file is missing on one side or the sizes differ.

    tools/p10a-compare.py <dir a> <dir b> [--label-a A --label-b B]
"""
import argparse
import math
import pathlib
import sys

import numpy as np


def read_pnm(path):
    data = path.read_bytes()
    fields, pos = [], 0
    while len(fields) < 4:
        while data[pos:pos + 1].isspace():
            pos += 1
        start = pos
        while not data[pos:pos + 1].isspace():
            pos += 1
        fields.append(data[start:pos])
    pos += 1
    kind, w, h, maxv = fields[0].decode(), int(fields[1]), int(fields[2]), int(fields[3])
    ch = 3 if kind == "P6" else 1
    dt = np.dtype(">u2") if maxv > 255 else np.uint8
    a = np.frombuffer(data, dtype=dt, count=w * h * ch, offset=pos).astype(np.float64)
    return a.reshape(h, w, ch), maxv


def psnr(a, b, peak):
    mse = float(np.mean((a - b) ** 2))
    return math.inf if mse == 0 else 10 * math.log10(peak * peak / mse)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("a")
    ap.add_argument("b")
    ap.add_argument("--label-a", default="a")
    ap.add_argument("--label-b", default="b")
    o = ap.parse_args()
    da, db = pathlib.Path(o.a), pathlib.Path(o.b)
    names = sorted({p.name for p in da.glob("*.p?m")} | {p.name for p in db.glob("*.p?m")})
    bad = 0
    print(f"| file | {o.label_a} vs {o.label_b} |")
    print("|---|---|")
    for n in names:
        pa, pb = da / n, db / n
        if not pa.exists() or not pb.exists():
            print(f"| {n} | missing in {o.label_a if not pa.exists() else o.label_b} |")
            bad = 1
            continue
        a, ma = read_pnm(pa)
        b, mb = read_pnm(pb)
        if a.shape != b.shape or ma != mb:
            print(f"| {n} | sizes differ: {a.shape} vs {b.shape} |")
            bad = 1
            continue
        if "mask" in n:
            ia, ib = a > 127, b > 127
            union = np.logical_or(ia, ib).sum()
            iou = np.logical_and(ia, ib).sum() / union if union else 1.0
            print(f"| {n} | IoU {iou:.4f}, mean abs difference {np.mean(np.abs(a - b)) / 255:.4f}, coverage {ia.mean():.4f} / {ib.mean():.4f} |")
        else:
            print(f"| {n} | PSNR {psnr(a, b, ma):.2f} dB, max abs difference {np.max(np.abs(a - b)):.0f} of {ma} |")
    return bad


if __name__ == "__main__":
    sys.exit(main())
