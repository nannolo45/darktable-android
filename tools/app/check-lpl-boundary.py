#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P9a item 2: the darktable side of the app reaches LightPhotoLibrary only through its host interface.

In app/app-engine/src/main, every file except the bridge's own (BRIDGE_FILES) may not name the LightPhotoLibrary agent:
no `app.dtandroid.lpl.` reference, no `LplLocal`, no `LplBridge`. A file may keep LightPhotoLibrary's own screens and
calls in regions marked `// region lpl-addon` ... `// endregion lpl-addon` (they move to the LightPhotoLibrary app in
P9a-2); there, and in its import lines, the agent's names are allowed, and a name imported from `app.dtandroid.lpl` may
not appear outside the regions. Comments are not looked at. Also: :darkroom and :library may not depend on :lpl.

Prints every violation with file and line; exits 1 when there is one. `--self-test` runs it on fixtures.
"""
import os
import re
import sys

BRIDGE_FILES = {"LplBridge.kt", "LplLocal.kt", "SyncService.kt", "SyncJob.kt", "LplScreens.kt", "KeystoreSecretBox.kt"}
FORBIDDEN = re.compile(r"app\.dtandroid\.lpl\.|\bLplLocal\b|\bLplBridge\b|\bAppHost\.(agent|servers|work|lplPhotoOf|syncLater)\b")
BEGIN = re.compile(r"^\s*//\s*region lpl-addon\b")
END = re.compile(r"^\s*//\s*endregion lpl-addon\b")


def strip_comments(lines):
    """The code of each line, comments blanked (line comments, block comments, KDoc)."""
    out, block = [], False
    for line in lines:
        code, i = "", 0
        while i < len(line):
            if block:
                j = line.find("*/", i)
                if j < 0:
                    i = len(line)
                else:
                    block, i = False, j + 2
            elif line.startswith("/*", i):
                block, i = True, i + 2
            elif line.startswith("//", i):
                break
            elif line[i] == '"':
                # blank a string literal (its words are text, not code)
                j = i + 1
                while j < len(line) and line[j] != '"':
                    j += 2 if line[j] == "\\" else 1
                code += '"' + " " * max(0, j - i - 1) + '"'
                i = j + 1
            else:
                code += line[i]
                i += 1
        out.append(code)
    return out


def check_source(name, text):
    problems = []
    raw = text.split("\n")
    code = strip_comments(raw)
    inside, imported = False, set()
    region = [False] * len(raw)
    for n, line in enumerate(raw):
        if BEGIN.match(line):
            inside = True
        elif END.match(line):
            inside = False
        region[n] = inside
    for n, line in enumerate(code):
        m = re.match(r"^\s*import app\.dtandroid\.lpl\.(\w+)(?:\s+as\s+(\w+))?", raw[n])
        if m:
            imported.add(m.group(2) or m.group(1))
    has_regions = any(region)
    for n, line in enumerate(code):
        if region[n] or raw[n].lstrip().startswith("import "):
            if raw[n].lstrip().startswith("import app.dtandroid.lpl.") and not has_regions:
                problems.append(f"{name}:{n + 1}: imports the LightPhotoLibrary agent outside the bridge")
            continue
        if FORBIDDEN.search(line):
            problems.append(f"{name}:{n + 1}: names the LightPhotoLibrary agent outside the bridge: {raw[n].strip()}")
        for w in imported:
            if re.search(r"\b" + re.escape(w) + r"\b", line):
                problems.append(f"{name}:{n + 1}: uses {w} (from app.dtandroid.lpl) outside an lpl-addon region")
    if inside:
        problems.append(f"{name}: a region lpl-addon is not closed")
    return problems


def check_repo(repo):
    problems = []
    src = os.path.join(repo, "app", "app-engine", "src", "main")
    for root, _, files in os.walk(src):
        for f in sorted(files):
            if not f.endswith(".kt") or f in BRIDGE_FILES:
                continue
            p = os.path.join(root, f)
            with open(p, encoding="utf-8") as fh:
                problems += check_source(os.path.relpath(p, repo), fh.read())
    for m in ("darkroom", "library"):
        p = os.path.join(repo, "app", m, "build.gradle.kts")
        with open(p, encoding="utf-8") as fh:
            for n, line in enumerate(fh.read().split("\n")):
                if re.search(r'project\(":lpl"\)', line) and not line.strip().startswith("//"):
                    problems.append(f"app/{m}/build.gradle.kts:{n + 1}: depends on :lpl")
    return problems


def self_test():
    ok = "package x\nimport app.dtandroid.real.Lpl\n// LplLocal in a comment\nfun f() = Lpl.host.syncAll() // LplBridge\nval s = \"LplLocal\"\n"
    bad1 = "package x\nfun f() = LplLocal.agent\n"
    bad2 = "package x\nimport app.dtandroid.lpl.PhotoRecord\nfun f(r: PhotoRecord) {}\n"
    region = ("package x\nimport app.dtandroid.lpl.PhotoRecord\n// region lpl-addon\nfun f(r: PhotoRecord) = LplLocal.agent\n"
              "// endregion lpl-addon\nfun g() = 1\n")
    leak = region + "fun h(r: PhotoRecord) {}\n"
    open_ = "package x\n// region lpl-addon\nfun f() = 1\n"
    assert check_source("ok", ok) == [], check_source("ok", ok)
    assert len(check_source("bad1", bad1)) == 1
    assert len(check_source("bad2", bad2)) >= 1
    assert check_source("region", region) == [], check_source("region", region)
    assert len(check_source("leak", leak)) == 1, check_source("leak", leak)
    assert len(check_source("open", open_)) == 1
    print("check-lpl-boundary self-test passed")


if __name__ == "__main__":
    if "--self-test" in sys.argv:
        self_test()
        sys.exit(0)
    repo = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
    found = check_repo(repo)
    for p in found:
        print(p)
    if found:
        print(f"{len(found)} LightPhotoLibrary boundary violation(s)")
        sys.exit(1)
    print("LightPhotoLibrary boundary: passed")
