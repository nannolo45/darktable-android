#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Compile darktable's own translations (upstream po/*.po) into the compact tables the app reads (brief LANG).

    tools/l10n/dt-l10n.py build <po dir> [--iso-codes <share>]  write schema/l10n/ from the po files at the pin
                       (<share> holds iso-codes/json/iso_639-2.json and locale/<lang>/LC_MESSAGES/iso_639-2.mo)
    tools/l10n/dt-l10n.py check <po dir>                        fail if schema/l10n/ is not what the po files give
    tools/l10n/dt-l10n.py keys                                  print the msgids the app uses (one per line)

The engine is built without NLS, so darktable's text reaches the app in English: the msgids of darktable's
translation. Desktop darktable looks each one up with gettext, with its context where the source gives one
(C_("section", "input"), NC_("blendmode", "color"), Q_("rendering intent|saturation")). The app does the same
lookup from these files:

  keys.txt        one key per line: `msgctxt TAB msgid` (msgctxt empty for none), sorted. Only the msgids the app can
                  show are kept (the strings of schema/ui-schema.json, schema/builtin-layouts.json,
                  schema/module-names.json, the preset and style names of docs/inventory/data/all_actions.txt and the
                  string literals of the app's Kotlin sources), with every context darktable has for them.
  <code>.txt      first line `# <code> <hash of keys.txt>`, then line i is the translation of key i, empty when
                  darktable has none (gettext then returns the msgid, and so does the app).
  languages.tsv   `code TAB name TAB android tag` of every language of po/LINGUAS plus English, in desktop's order
                  and with desktop's names (preferences > general > interface language: the language's name in
                  that language from iso-codes' iso_639-2, then the code in brackets; English as "English").
  contexts.tsv    `op TAB role TAB msgid TAB msgctxt`: the context desktop uses for a string of the control schema.
                  The schema lost the contexts (Q_ strips them), so they are found again from the po references:
                  the context whose references include the module's own source file (src/iop/<op>.c or its
                  introspection file). role is `name` for the module's name (desktop's C_("modulename", ...)),
                  `section` for section labels, `*` for any other string.

As gettext does: fuzzy entries, obsolete (#~) entries and empty translations are skipped; a plural entry
(msgid_plural) answers a lookup of its msgid with msgstr[0]. A msgid darktable only has with contexts is also
answered without one (the schema has no contexts): with the first of its contexts in keys.txt's sorted order
that is not `preferences` (Dt10n.parse in the app).
"""
import glob
import hashlib
import json
import os
import re
import sys

REPO = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
OUT = os.path.join(REPO, "schema", "l10n")


def unesc(s):
    out, i = [], 0
    while i < len(s):
        c = s[i]
        if c == "\\" and i + 1 < len(s):
            n = s[i + 1]
            i += 2
            out.append({"n": "\n", "t": "\t", '"': '"', "\\": "\\", "r": "\r", "a": "\a"}.get(n, "\\" + n))
        else:
            out.append(c)
            i += 1
    return "".join(out)


def esc(s):
    return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t").replace("\r", "\\r")


def parse(text):
    """The entries of a po file's text: dicts with msgctxt, msgid, msgid_plural, msgstr / msgstr[n], flags, refs."""
    entries, cur, key = [], {}, None

    def flush():
        nonlocal cur, key
        if "msgid" in cur:
            entries.append(cur)
        cur, key = {}, None

    for line in text.splitlines():
        if line.startswith("#~"):
            # obsolete entry: gettext never answers with it
            flush()
            cur = {}
            continue
        if line.startswith("#,"):
            if "msgid" in cur:
                flush()
            cur.setdefault("flags", set()).update(f.strip() for f in line[2:].split(","))
            continue
        if line.startswith("#:"):
            if "msgid" in cur:
                flush()
            cur.setdefault("refs", []).extend(r.rsplit(":", 1)[0] for r in line[2:].split())
            continue
        if line.startswith("#"):
            continue
        if not line.strip():
            flush()
            continue
        m = re.match(r'^(msgctxt|msgid_plural|msgid|msgstr(?:\[\d+\])?)\s+"(.*)"\s*$', line)
        if m:
            k = m.group(1)
            if k in ("msgctxt", "msgid") and "msgid" in cur and (k == "msgctxt" or "msgstr" in cur or "msgstr[0]" in cur):
                flush()
            key = k
            cur[k] = m.group(2)
            continue
        m = re.match(r'^"(.*)"\s*$', line)
        if m and key:
            cur[key] += m.group(1)
    flush()
    for e in entries:
        for k in list(e):
            if k not in ("flags", "refs"):
                e[k] = unesc(e[k])
    return entries


def translations(entries):
    """{(msgctxt or '', msgid): msgstr} as gettext answers gettext()/pgettext(): no fuzzy, no empty, plural -> [0]."""
    out = {}
    for e in entries:
        mid = e.get("msgid", "")
        if not mid or "fuzzy" in e.get("flags", ()):
            continue
        s = e["msgstr[0]"] if "msgid_plural" in e else e.get("msgstr", "")
        if not s:
            continue
        out.setdefault((e.get("msgctxt", ""), mid), s)
    return out


# ------------------------------------------------------------------ which msgids the app shows

def _strings(o, acc):
    if isinstance(o, str):
        acc.add(o)
    elif isinstance(o, dict):
        for v in o.values():
            _strings(v, acc)
    elif isinstance(o, list):
        for v in o:
            _strings(v, acc)


def name_segments(name):
    """The segments of a preset or style name as desktop translates them (dt_util_localize_segmented_name)."""
    builtin = name.startswith("_builtin_")
    return [s.strip().removeprefix("_l10n_") for s in name.removeprefix("_builtin_").split("|")] if builtin or "_l10n_" in name else []


KOTLIN_LITERAL = re.compile(r'"((?:[^"\\\n]|\\.)*)"')


def kotlin_literals(text):
    out = set()
    for m in KOTLIN_LITERAL.finditer(text):
        s = m.group(1)
        if "${" in s:
            continue
        out.add(s.replace('\\"', '"').replace("\\n", "\n").replace("\\t", "\t").replace("\\$", "$").replace("\\\\", "\\"))
    return out


def candidates(repo=REPO):
    """Every string the app can show that may be a darktable msgid (a superset; only the po's msgids are kept)."""
    acc = set()
    for f in ("ui-schema.json", "builtin-layouts.json", "module-names.json"):
        p = os.path.join(repo, "schema", f)
        if os.path.exists(p):
            with open(p, encoding="utf-8") as fh:
                _strings(json.load(fh), acc)
    actions = os.path.join(repo, "docs", "inventory", "data", "all_actions.txt")
    if os.path.exists(actions):
        with open(actions, encoding="utf-8") as fh:
            for line in fh:
                path = re.sub(r"\s+\*?\s*\d+\s*$", "", line.rstrip("\n"))
                for seg in path.split("/"):
                    acc.add(seg)
                    acc.update(name_segments(seg))
    for f in glob.glob(os.path.join(repo, "app", "*", "src", "main", "**", "*.kt"), recursive=True):
        with open(f, encoding="utf-8") as fh:
            acc |= kotlin_literals(fh.read())
    # names stored with darktable's prefixes (presets, styles) are looked up by segment
    for s in list(acc):
        acc.update(name_segments(s))
    return acc


def used_keys(pot_entries, cands):
    """The keys (msgctxt, msgid) of the template the app needs: every context of every candidate msgid."""
    keys = set()
    for e in pot_entries:
        mid = e.get("msgid", "")
        if mid and mid in cands:
            keys.add((e.get("msgctxt", ""), mid))
    return sorted(keys)


# ------------------------------------------------------------------ contexts of the schema's strings

def module_files(op):
    return {f"../src/iop/{op}.c", f"../build/lib/darktable/plugins/introspection_{op}.c"}


def schema_contexts(pot_entries, schema):
    """[(op, role, msgid, msgctxt)]: the context desktop's source of module op uses for a string of its schema."""
    variants = {}
    for e in pot_entries:
        mid = e.get("msgid", "")
        if mid:
            variants.setdefault(mid, []).append((e.get("msgctxt", ""), set(e.get("refs", ()))))
    out = set()
    for op, m in sorted(schema.get("modules", {}).items()):
        files = module_files(op)
        roles = {}

        def walk(c):
            if isinstance(c, dict):
                kind = c.get("kind")
                for k, v in c.items():
                    if isinstance(v, str):
                        role = "section" if kind == "section" and k == "label" else "*"
                        roles.setdefault(v, set()).add(role)
                    else:
                        walk(v)
            elif isinstance(c, list):
                for v in c:
                    walk(v)

        walk({k: v for k, v in m.items() if k != "name"})
        if isinstance(m.get("name"), str):
            roles.setdefault(m["name"], set()).add("name")
        for s, rs in roles.items():
            vs = variants.get(s)
            if not vs or len(vs) < 2:
                continue
            here = [ctx for ctx, refs in vs if refs & files]
            for role in sorted(rs):
                if role == "name" and any(ctx == "modulename" for ctx, _ in vs):
                    ctx = "modulename"
                elif role == "section" and "section" in here:
                    ctx = "section"
                else:
                    rest = [c for c in here if c not in ("section", "modulename")] if len(here) > 1 else here
                    ctx = rest[0] if len(rest) == 1 else ""
                if ctx:
                    out.add((op, role, s, ctx))
    return sorted(out)


# ------------------------------------------------------------------ languages, as desktop lists them

def linguas(po_dir):
    with open(os.path.join(po_dir, "LINGUAS"), encoding="utf-8") as f:
        return [l.strip() for l in f if l.strip() and not l.startswith("#")]


def android_tag(code):
    """The BCP 47 tag Android is given for a darktable language code (ko_KR -> ko-KR, sr@latin -> sr-Latn)."""
    if code == "en@truecase":
        return "en"
    base, _, mod = code.partition("@")
    lang, _, region = base.partition("_")
    tag = lang
    if mod == "latin":
        tag += "-Latn"
    if region:
        tag += "-" + region
    return tag


def language_names(codes, iso_dir):
    """{code: desktop's name}: _dt_get_language_names in src/common/l10n.c, from iso-codes' iso_639-2."""
    import gettext
    names = {c: c for c in codes}
    with open(os.path.join(iso_dir, "iso-codes", "json", "iso_639-2.json"), encoding="utf-8") as f:
        iso = json.load(f)["639-2"]
    locale_dir = os.path.join(iso_dir, "locale")

    def tr(lang, s):
        mo = os.path.join(locale_dir, lang, "LC_MESSAGES", "iso_639-2.mo")
        if not os.path.exists(mo):
            return s
        with open(mo, "rb") as fh:
            return gettext.GNUTranslations(fh).gettext(s)

    for e in iso:
        name, a2, a3 = e.get("name"), e.get("alpha_2"), e.get("alpha_3")
        if not name or not (a2 or a3):
            continue
        for code in codes:
            base = re.split(r"[_@]", code)[0]
            if base not in (a2, a3):
                continue
            loc = tr(code, name)
            if loc == name and code != base:
                loc = tr(base, name)
            names[code] = f"{loc.split(';')[0]} ({code})"
    return names


def casefold_key(s):
    return s.casefold()


# ------------------------------------------------------------------ writing and checking

def keys_text(keys):
    return "".join(f"{esc(c)}\t{esc(m)}\n" for c, m in keys)


def keys_hash(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]


def language_text(code, keys, khash, table):
    lines = [f"# {code} {khash}\n"]
    for c, m in keys:
        t = table.get((c, m), "")
        lines.append(esc(t if t != m else "") + "\n")
    return "".join(lines)


def build_all(po_dir, repo=REPO):
    """{file name: text} of schema/l10n/ (without languages.tsv)."""
    with open(os.path.join(po_dir, "darktable.pot"), encoding="utf-8") as f:
        pot = parse(f.read())
    keys = used_keys(pot, candidates(repo))
    kt = keys_text(keys)
    kh = keys_hash(kt)
    files = {"keys.txt": kt}
    for code in linguas(po_dir):
        with open(os.path.join(po_dir, f"{code}.po"), encoding="utf-8") as f:
            files[f"{code}.txt"] = language_text(code, keys, kh, translations(parse(f.read())))
    with open(os.path.join(repo, "schema", "ui-schema.json"), encoding="utf-8") as f:
        schema = json.load(f)
    keyset = set(keys)
    files["contexts.tsv"] = "".join(f"{op}\t{role}\t{esc(m)}\t{esc(c)}\n" for op, role, m, c in schema_contexts(pot, schema) if (c, m) in keyset)
    return files


def write_languages(po_dir, iso_dir, out):
    codes = linguas(po_dir)
    names = language_names(codes, iso_dir) if iso_dir else {c: c for c in codes}
    rows = [("C", "English", "en")] + [(c, names[c], android_tag(c)) for c in codes]
    rows.sort(key=lambda r: casefold_key(r[1]))
    with open(os.path.join(out, "languages.tsv"), "w", encoding="utf-8", newline="\n") as f:
        f.write("".join(f"{c}\t{n}\t{t}\n" for c, n, t in rows))


def main(argv):
    if len(argv) >= 3 and argv[1] == "build":
        po_dir = argv[2]
        iso = argv[argv.index("--iso-codes") + 1] if "--iso-codes" in argv else None
        os.makedirs(OUT, exist_ok=True)
        files = build_all(po_dir)
        for old in glob.glob(os.path.join(OUT, "*.txt")) + glob.glob(os.path.join(OUT, "*.tsv")):
            if os.path.basename(old) not in files and os.path.basename(old) != "languages.tsv":
                os.remove(old)
        for name, text in files.items():
            with open(os.path.join(OUT, name), "w", encoding="utf-8", newline="\n") as f:
                f.write(text)
        if iso or not os.path.exists(os.path.join(OUT, "languages.tsv")):
            write_languages(po_dir, iso, OUT)
        n = files["keys.txt"].count("\n")
        size = sum(len(t.encode("utf-8")) for t in files.values())
        print(f"schema/l10n: {n} keys, {len(files) - 2} languages, {size} bytes")
        return 0
    if len(argv) == 3 and argv[1] == "check":
        po_dir = argv[2]
        problems = []
        with open(os.path.join(po_dir, "darktable.pot"), encoding="utf-8") as f:
            pot = parse(f.read())
        with open(os.path.join(OUT, "keys.txt"), encoding="utf-8") as f:
            kt = f.read()
        keys = [tuple(unesc(x) for x in l.split("\t", 1)) for l in kt.splitlines()]
        kh = keys_hash(kt)
        for code in linguas(po_dir):
            with open(os.path.join(po_dir, f"{code}.po"), encoding="utf-8") as f:
                want = language_text(code, keys, kh, translations(parse(f.read())))
            p = os.path.join(OUT, f"{code}.txt")
            have = open(p, encoding="utf-8").read() if os.path.exists(p) else ""
            if want != have:
                problems.append(f"schema/l10n/{code}.txt is not what po/{code}.po gives")
        langs = [l.split("\t")[0] for l in open(os.path.join(OUT, "languages.tsv"), encoding="utf-8").read().splitlines()]
        if sorted(langs) != sorted(["C"] + linguas(po_dir)):
            problems.append("schema/l10n/languages.tsv does not list po/LINGUAS and English")
        cfg = os.path.join(REPO, "app", "app-engine", "src", "main", "res", "xml", "locales_config.xml")
        tags = {l.split("\t")[2] for l in open(os.path.join(OUT, "languages.tsv"), encoding="utf-8").read().splitlines()}
        if os.path.exists(cfg) and set(re.findall(r'android:name="([^"]+)"', open(cfg, encoding="utf-8").read())) != tags:
            problems.append("locales_config.xml does not list the Android tags of schema/l10n/languages.tsv")
        new = sorted(set(used_keys(pot, candidates())) - set(keys))
        for c, m in new[:40]:
            print(f"note: the app now uses {m!r}{' (' + c + ')' if c else ''}, not in keys.txt yet (shown in English until the tables are rebuilt)")
        for p in problems:
            print(p)
        print(f"{len(keys)} keys, {len(langs) - 1} translations, {len(new)} new msgids, {len(problems)} problems")
        return 1 if problems else 0
    if len(argv) == 2 and argv[1] == "keys":
        print("\n".join(sorted(candidates())))
        return 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
