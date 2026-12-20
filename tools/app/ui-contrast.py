#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P8k: WCAG contrast of every text colour token on the surfaces it is drawn on, per skin and mode.
Usage: python3 -I tools/app/ui-contrast.py [--check]   (--check: exit 1 if a text colour is under 4.5:1)"""
import json, sys, pathlib
D = pathlib.Path(__file__).resolve().parents[2] / "app/ui-theme"
def load(*names):
    t = {}
    for n in names:
        t.update(json.loads((D / n).read_text()))
    return t
SETS = {  # as DtTokens.load(skin, variant) layers them (Tokens.kt)
    "darktable dark": ["tokens.json"],
    "darktable light": ["tokens.json", "light-tokens.json"],
    "modern dark": ["tokens.json", "modern-tokens.json", "l1-tokens.json"],
    "modern light": ["tokens.json", "modern-tokens.json", "l1-tokens.json", "modern-light-tokens.json"],
    # brief P12a: mid grey of the older skins, and the Sumi and Soft skins in their three variants
    "darktable mid": ["tokens.json", "mid-tokens.json"],
    "modern mid": ["tokens.json", "modern-tokens.json", "l1-tokens.json", "modern-mid-tokens.json"],
    "sumi dark": ["tokens.json", "sumi-tokens.json"],
    "sumi mid": ["tokens.json", "sumi-tokens.json", "sumi-mid-tokens.json"],
    "sumi light": ["tokens.json", "sumi-tokens.json", "sumi-light-tokens.json"],
    # brief P12c: the round-3 skins
    "filmbox dark": ["tokens.json", "filmbox-tokens.json"],
    "filmbox mid": ["tokens.json", "filmbox-tokens.json", "filmbox-mid-tokens.json"],
    "filmbox light": ["tokens.json", "filmbox-tokens.json", "filmbox-light-tokens.json"],
    "instant dark": ["tokens.json", "instant-tokens.json"],
    "instant mid": ["tokens.json", "instant-tokens.json", "instant-mid-tokens.json"],
    "instant light": ["tokens.json", "instant-tokens.json", "instant-light-tokens.json"],
    "grade dark": ["tokens.json", "grade-tokens.json"],
    "grade mid": ["tokens.json", "grade-tokens.json", "grade-mid-tokens.json"],
    "grade light": ["tokens.json", "grade-tokens.json", "grade-light-tokens.json"],
    "soft dark": ["tokens.json", "modern-tokens.json", "l1-tokens.json", "soft-tokens.json"],
    "soft mid": ["tokens.json", "modern-tokens.json", "l1-tokens.json", "soft-tokens.json", "soft-mid-tokens.json"],
    "soft light": ["tokens.json", "modern-tokens.json", "l1-tokens.json", "soft-tokens.json", "soft-light-tokens.json"],
}
TEXT = ["text", "textStrong", "textBright", "textMuted", "textDim", "accent", "accentTab", "destructive"]
SURF = ["bg", "panel", "header", "raised"]
def lum(h):
    h = h.lstrip("#")[-6:]
    c = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    c = [x / 12.92 if x <= 0.03928 else ((x + 0.055) / 1.055) ** 2.4 for x in c]
    return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]
def ratio(a, b):
    la, lb = sorted([lum(a), lum(b)], reverse=True)
    return (la + 0.05) / (lb + 0.05)
fail = 0
for name, files in SETS.items():
    t = load(*[f for f in files if (D / f).exists()])
    print(f"## {name}\n| text \\ on | " + " | ".join(SURF) + " |\n|---|" + "---|" * len(SURF))
    for k in TEXT:
        cells = []
        for s in SURF:
            r = ratio(t["color." + k], t["color." + s])
            if r < 4.5: fail += 1
            cells.append(f"{r:.1f}" + ("" if r >= 4.5 else " ✗"))
        print(f"| {k} | " + " | ".join(cells) + " |")
    print()
print(f"under 4.5:1: {fail}")
sys.exit(1 if fail and "--check" in sys.argv else 0)
