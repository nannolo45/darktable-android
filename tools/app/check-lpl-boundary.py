#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P9a item 2, P9b: darktable runs without LightPhotoLibrary; the add-on is compiled into the lpl build only.

app/app-engine has two builds (product flavors): `plain` (darktable only) and `lpl` (darktable with the LightPhotoLibrary
add-on). The darktable side is app-engine's `src/main` and `src/plain`: no file there may name LightPhotoLibrary's code
(no `app.dtandroid.lpl.` or `app.dtandroid.lplui.` reference, no `LplLocal`, no `LplBridge`); it reaches the add-on only
through `Lpl.host` (LplHost) and the few hooks each build defines (`LplVm`, the add-on's pages), which `src/lpl` carries
out and `src/plain` leaves empty. Comments and strings are not looked at. Also:
  - app-engine/build.gradle.kts names :lpl and :lpl-ui only in `lpl...Implementation` lines (the plain build compiles
    without them; CI builds it);
  - the main manifest declares no LightPhotoLibrary link, job or service (they are in src/lpl/AndroidManifest.xml); since
    brief P10b it may ask for the network (darktable's AI model downloads, settings › AI, the owner's decision);
  - :darkroom and :library do not depend on :lpl.

Prints every violation with file and line; exits 1 when there is one. `--self-test` runs it on fixtures.
"""
import os
import re
import sys

FORBIDDEN = re.compile(r"app\.dtandroid\.lpl(ui)?\.|\bLplLocal\b|\bLplBridge\b|\bAppHost\.(agent|servers|work|lplPhotoOf|syncLater)\b")
LPL_PROJECT = re.compile(r'project\(":lpl(-ui)?"\)')
# brief P10b: INTERNET and ACCESS_NETWORK_STATE are allowed in the main manifest (AI model downloads); the boot permission
# and LightPhotoLibrary's own entries stay in the lpl build
MANIFEST_FORBIDDEN = re.compile(r"android\.permission\.RECEIVE_BOOT_COMPLETED|\blpldt\b|\.SyncJob\b|\.SyncService\b|lplshell")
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
    for n, line in enumerate(code):
        if FORBIDDEN.search(line):
            problems.append(f"{name}:{n + 1}: names LightPhotoLibrary's code on the darktable side: {raw[n].strip()}")
        if re.match(r"^\s*//\s*(end)?region lpl-addon\b", raw[n]):
            problems.append(f"{name}:{n + 1}: an lpl-addon region on the darktable side (it belongs in src/lpl since P9b)")
    return problems


def check_gradle(name, text):
    """:lpl and :lpl-ui only for the lpl build (lplImplementation, androidTestLplImplementation, ...)."""
    problems = []
    for n, line in enumerate(text.split("\n")):
        t = line.strip()
        if t.startswith("//") or not LPL_PROJECT.search(t):
            continue
        if not re.match(r"^\"?(androidTest|test)?[lL]pl(Implementation|Api|CompileOnly)\"?\(", t):
            problems.append(f"{name}:{n + 1}: :lpl or :lpl-ui outside the lpl build: {t}")
    return problems


def check_manifest(name, text):
    problems = []
    for n, line in enumerate(text.split("\n")):
        if "<!--" in line and "-->" in line and line.strip().startswith("<!--"):
            continue
        if MANIFEST_FORBIDDEN.search(line):
            problems.append(f"{name}:{n + 1}: LightPhotoLibrary or network entry in a manifest of the plain build: {line.strip()}")
    return problems


def check_repo(repo):
    problems = []
    eng = os.path.join(repo, "app", "app-engine")
    for part in ("main", "plain"):
        src = os.path.join(eng, "src", part)
        for root, _, files in os.walk(src):
            for f in sorted(files):
                p = os.path.join(root, f)
                if f.endswith(".kt"):
                    with open(p, encoding="utf-8") as fh:
                        problems += check_source(os.path.relpath(p, repo), fh.read())
                elif f == "AndroidManifest.xml":
                    with open(p, encoding="utf-8") as fh:
                        problems += check_manifest(os.path.relpath(p, repo), strip_xml_comments(fh.read()))
    with open(os.path.join(eng, "build.gradle.kts"), encoding="utf-8") as fh:
        problems += check_gradle("app/app-engine/build.gradle.kts", fh.read())
    if not os.path.isdir(os.path.join(eng, "src", "plain")):
        problems.append("app/app-engine/src/plain: missing (the plain build's no-op add-on hooks)")
    for m in ("darkroom", "library"):
        p = os.path.join(repo, "app", m, "build.gradle.kts")
        with open(p, encoding="utf-8") as fh:
            for n, line in enumerate(fh.read().split("\n")):
                if re.search(r'project\(":lpl"\)', line) and not line.strip().startswith("//"):
                    problems.append(f"app/{m}/build.gradle.kts:{n + 1}: depends on :lpl")
    return problems


def strip_xml_comments(text):
    """XML comments blanked, line count kept."""
    return re.sub(r"<!--.*?-->", lambda m: "\n" * m.group(0).count("\n"), text, flags=re.S)


def self_test():
    ok = "package x\nimport app.dtandroid.real.Lpl\n// LplLocal in a comment\nfun f() = Lpl.host.syncAll() // LplBridge\nval s = \"LplLocal\"\n"
    bad1 = "package x\nfun f() = LplLocal.agent\n"
    bad2 = "package x\nimport app.dtandroid.lpl.PhotoRecord\nfun f(r: PhotoRecord) {}\n"
    bad3 = "package x\nfun f() = app.dtandroid.lplui.SharedUi\n"
    region = "package x\n// region lpl-addon\nfun f() = 1\n// endregion lpl-addon\n"
    assert check_source("ok", ok) == [], check_source("ok", ok)
    assert len(check_source("bad1", bad1)) == 1
    assert len(check_source("bad2", bad2)) == 1
    assert len(check_source("bad3", bad3)) == 1
    assert len(check_source("region", region)) == 2
    g_ok = 'dependencies {\n    "lplImplementation"(project(":lpl"))\n    lplImplementation(project(":lpl-ui"))\n' \
           '    androidTestLplImplementation(testFixtures(project(":lpl")))\n    // implementation(project(":lpl"))\n' \
           '    implementation(project(":library"))\n}\n'
    g_bad = 'dependencies {\n    implementation(project(":lpl"))\n    androidTestImplementation(testFixtures(project(":lpl")))\n}\n'
    assert check_gradle("ok", g_ok) == [], check_gradle("ok", g_ok)
    assert len(check_gradle("bad", g_bad)) == 2
    m_ok = '<manifest>\n<!-- no lpldt here -->\n<uses-permission android:name="android.permission.INTERNET" />\n</manifest>\n'
    m_bad = '<manifest>\n<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />\n<data android:scheme="lpldt" />\n</manifest>\n'
    assert check_manifest("ok", strip_xml_comments(m_ok)) == []
    assert len(check_manifest("bad", strip_xml_comments(m_bad))) == 2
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
