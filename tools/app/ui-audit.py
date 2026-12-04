#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P8k: what the darktable screens use, per kind (text styles, heights, spacing, radii) and where screen code
bypasses the tokens. Reads a git revision (default: the working tree), LightPhotoLibrary's screens left out.
Usage: python3 -I tools/app/ui-audit.py [REV]"""
import collections, re, subprocess, sys, pathlib
ROOT = pathlib.Path(__file__).resolve().parents[2]
REV = sys.argv[1] if len(sys.argv) > 1 else None
DIRS = ["app/darkroom/src/main", "app/app-engine/src/main", "app/app/src/main"]
def files():
    if REV:
        out = subprocess.run(["git", "-C", str(ROOT), "ls-tree", "-r", "--name-only", REV, "--", *DIRS], capture_output=True, text=True).stdout.split()
    else:
        out = [str(p.relative_to(ROOT)) for d in DIRS for p in (ROOT / d).rglob("*.kt")]
    return sorted(f for f in out if f.endswith(".kt") and "/Lpl" not in f)
def read(f):
    if REV: return subprocess.run(["git", "-C", str(ROOT), "show", f"{REV}:{f}"], capture_output=True, text=True).stdout
    return (ROOT / f).read_text()
PAT = {
    "text style": r"DtTheme\.type\.([a-zA-Z]+)",
    "height / size": r"\.(?:height|heightIn|size)\((?:min = )?DtTheme\.(?:sizes|l1)\.([a-zA-Z]+)",
    "spacing": r"(?:DtTheme\.space|\bsp|\binset)\.([a-zA-Z0-9]+)",
    "corner radius": r"RoundedCornerShape\([^)]*?DtTheme\.sizes\.(radius[A-Za-z]+)|(CircleShape)",
}
BYPASS = {"literal dp/sp": r"\b\d+(?:\.\d+)?\.(?:dp|sp)\b", "literal colour": r"\bColor\(0x", "fontSize/fontWeight in screen code": r"\bfont(?:Size|Weight)\s*=",
          "sizes.touch used as a button or row height": r"\.height\(DtTheme\.sizes\.touch\)"}
tot = {k: collections.Counter() for k in PAT}; where = {k: collections.defaultdict(set) for k in PAT}; byp = collections.defaultdict(list)
for f in files():
    src = read(f); short = f.split("/")[-1]
    for k, p in PAT.items():
        for m in re.finditer(p, src):
            v = next(g for g in m.groups() if g)
            tot[k][v] += 1; where[k][v].add(short)
    for k, p in BYPASS.items():
        n = len(re.findall(p, src))
        if n: byp[k].append(f"{short} ({n})")
print(f"Revision: {REV or 'working tree'}\n")
for k in PAT:
    print(f"### {k}\n| token | uses | files |\n|---|---|---|")
    for v, n in tot[k].most_common():
        fs = sorted(where[k][v]); print(f"| {v} | {n} | {', '.join(fs[:8])}{' …+%d' % (len(fs) - 8) if len(fs) > 8 else ''} |")
    print()
print("### bypasses of the tokens")
for k in BYPASS: print(f"- {k}: {', '.join(byp[k]) if byp[k] else 'none'}")
