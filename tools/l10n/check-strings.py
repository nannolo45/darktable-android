#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Fail when a translation of the app's own text is missing or does not match (brief P9m).

For every Android resource folder under app/*/src/*/res that has `values/` and a `values-<language>/`, every string and plural
of `values/` must exist in the language's folder with the same format arguments, and the language's folder must not
have a key `values/` lacks. A string marked translatable="false" is not compared.

Across folders: one key with different format arguments in two modules is a problem. Android merges the modules'
resources and the app module's text wins, so a library screen formatting its own string then gets the other module's
and can crash (21 Dec 2026: settings › AI "download" crashed on app-engine's ai_downloading with three arguments).

    tools/l10n/check-strings.py [app dir]
    tools/l10n/check-strings.py --self-test
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

LANGUAGES = ["it"]
ARG = re.compile(r"%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z%]")


def args(text):
    """The format arguments of a string, by position: ['1$s', '2$d'], '%%' and '%n' left out."""
    out = []
    n = 0
    for m in ARG.finditer(text or ""):
        a = m.group(0)
        if a in ("%%", "%n"):
            continue
        if re.match(r"%\d+\$", a):
            out.append(a[1:])
        else:
            n += 1
            out.append(f"{n}${a[-1]}")
    return sorted(out)


def read(folder):
    """{key: ('string', text) or ('plurals', {quantity: text})} of all xml files of a values folder."""
    items = {}
    for f in sorted(glob.glob(os.path.join(folder, "*.xml"))):
        for e in ET.parse(f).getroot():
            name = e.get("name")
            if name is None or e.get("translatable") == "false":
                continue
            if e.tag == "string":
                items[name] = ("string", "".join(e.itertext()))
            elif e.tag == "plurals":
                items[name] = ("plurals", {i.get("quantity"): "".join(i.itertext()) for i in e.findall("item")})
    return items


def check_folder(res, lang):
    base, tr = read(os.path.join(res, "values")), read(os.path.join(res, f"values-{lang}"))
    problems = []
    for k, (kind, v) in base.items():
        if k not in tr:
            problems.append(f"{res}: values-{lang} has no {k}")
            continue
        tkind, tv = tr[k]
        if tkind != kind:
            problems.append(f"{res}: {k} is a {kind} in values and a {tkind} in values-{lang}")
        elif kind == "string":
            if args(v) != args(tv):
                problems.append(f"{res}: {k}: format arguments differ: {args(v)} in values, {args(tv)} in values-{lang}")
        else:
            for q in ("one", "other"):
                if q not in tv:
                    problems.append(f"{res}: {k}: values-{lang} has no quantity {q}")
            for q, t in tv.items():
                want = args(v.get(q) or v.get("other", ""))
                if args(t) != want:
                    problems.append(f"{res}: {k}[{q}]: format arguments differ: {want} in values, {args(t)} in values-{lang}")
    for k in tr:
        if k not in base:
            problems.append(f"{res}: values-{lang} has {k}, values does not")
    return problems, len(base)


def check_clashes(folders):
    """[problem] for every key whose format arguments differ between [folders] (values folders of different modules)."""
    seen = {}
    for f in folders:
        for k, (kind, v) in read(f).items():
            a = args(v) if kind == "string" else args(v.get("other", ""))
            seen.setdefault(k, []).append((f, a))
    problems = []
    for k, found in sorted(seen.items()):
        if len({tuple(a) for _, a in found}) > 1:
            problems.append(f"{k}: same key, different format arguments: " + ", ".join(f"{a} in {f}" for f, a in found))
    return problems


def main(argv):
    if len(argv) == 2 and argv[1] == "--self-test":
        return self_test()
    root = argv[1] if len(argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app")
    problems, total = [], 0
    for res in sorted(glob.glob(os.path.join(root, "*", "src", "*", "res"))):
        if not os.path.isdir(os.path.join(res, "values")):
            continue
        for lang in LANGUAGES:
            if not os.path.isdir(os.path.join(res, f"values-{lang}")):
                # a folder with text of its own must have its translation; one with only app_name need not
                if any(v[0] == "string" and k != "app_name" for k, v in read(os.path.join(res, "values")).items()) or \
                   any(v[0] == "plurals" for v in read(os.path.join(res, "values")).values()):
                    problems.append(f"{res}: no values-{lang} folder")
                continue
            p, n = check_folder(res, lang)
            problems += p
            total += n
    for sub in ["values"] + [f"values-{lang}" for lang in LANGUAGES]:
        problems += check_clashes([f for f in sorted(glob.glob(os.path.join(root, "*", "src", "*", "res", sub))) if os.path.isdir(f)])
    for p in problems:
        print(p)
    print(f"{total} strings checked, {len(problems)} problem(s)")
    return 1 if problems else 0


def self_test():
    import shutil
    import tempfile
    d = tempfile.mkdtemp()
    try:
        def w(path, text):
            os.makedirs(os.path.dirname(path), exist_ok=True)
            open(path, "w", encoding="utf-8").write(f'<resources>{text}</resources>')
        res = os.path.join(d, "m", "src", "main", "res")
        w(os.path.join(res, "values", "a.xml"), '<string name="a">one %1$s of %2$d</string><string name="b">plain</string><string name="n" translatable="false">x</string>'
          '<plurals name="p"><item quantity="one">%d photo</item><item quantity="other">%d photos</item></plurals>')
        w(os.path.join(res, "values-it", "a.xml"), '<string name="a">%2$d: %1$s</string><string name="b">semplice</string>'
          '<plurals name="p"><item quantity="one">%d foto</item><item quantity="other">%d foto</item></plurals>')
        ok, _ = check_folder(res, "it")
        assert ok == [], ok
        w(os.path.join(res, "values-it", "a.xml"), '<string name="a">%1$s</string><string name="c">extra</string>'
          '<plurals name="p"><item quantity="one">una foto</item></plurals>')
        bad, _ = check_folder(res, "it")
        text = "\n".join(bad)
        for want in ("has no b", "format arguments differ", "values has not" if False else "values does not", "no quantity other", "[one]"):
            assert want in text, (want, text)
        other = os.path.join(d, "n", "src", "main", "res", "values")
        w(os.path.join(other, "a.xml"), '<string name="a">%1$d %%</string><string name="b">fine</string>')
        clash = check_clashes([os.path.join(res, "values"), other])
        assert len(clash) == 1 and clash[0].startswith("a:"), clash
        assert args("%d%% of %s") == ["1$d", "2$s"], args("%d%% of %s")
    finally:
        shutil.rmtree(d)
    print("self-test passed")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
