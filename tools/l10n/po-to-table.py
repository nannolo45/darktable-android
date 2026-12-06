#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Compile darktable's own translation (po/it.po) into the table the app applies (brief P9m).

    tools/l10n/po-to-table.py <it.po> <out.tsv>          write the table
    tools/l10n/po-to-table.py --check <it.po> <table>    fail if <table> is not what <it.po> gives

The engine is built without NLS, so darktable's text reaches the app in English (module names, control labels,
combobox entries, tooltips). The app looks each string up here by darktable's msgid. One line per entry:
`msgid TAB msgstr`, with backslash, newline and tab written as \\ \n \t. The schema JSON has darktable's
gettext contexts removed, so an entry with no context wins over one with a context (the first context seen wins
when only contexts exist). Dropped: the `preferences` context (darktable's preferences dialog, which the app
does not have), entries with a plural form, empty and fuzzy translations, and entries whose translation equals
the msgid (an unknown string is shown as it is anyway).
"""
import re
import sys


def unesc(s):
    out, i = [], 0
    while i < len(s):
        c = s[i]
        if c == "\\" and i + 1 < len(s):
            n = s[i + 1]
            i += 2
            out.append({"n": "\n", "t": "\t", '"': '"', "\\": "\\"}.get(n, "\\" + n))
        else:
            out.append(c)
            i += 1
    return "".join(out)


def esc(s):
    return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")


def parse(path):
    entries, cur, key = [], {}, None

    def flush():
        nonlocal cur, key
        if "msgid" in cur:
            entries.append(cur)
        cur, key = {}, None

    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if line.startswith("#,"):
                cur["flags"] = line
                continue
            if line.startswith("#~"):
                flush()
                continue
            if line.startswith("#"):
                continue
            if not line.strip():
                flush()
                continue
            m = re.match(r'^(msgctxt|msgid_plural|msgid|msgstr(?:\[\d\])?)\s+"(.*)"$', line)
            if m:
                k = m.group(1)
                if k == "msgctxt" and "msgid" in cur:
                    flush()
                if k == "msgid" and "msgid" in cur:
                    flush()
                key = k
                cur[k] = m.group(2)
                continue
            m = re.match(r'^"(.*)"$', line)
            if m and key:
                cur[key] += m.group(1)
    flush()
    for e in entries:
        for k in e:
            if k != "flags":
                e[k] = unesc(e[k])
    return entries


def build(path):
    plain, ctx = {}, {}
    for e in parse(path):
        mid, mstr = e.get("msgid", ""), e.get("msgstr", "")
        if not mid or not mstr or "msgid_plural" in e or "fuzzy" in e.get("flags", ""):
            continue
        c = e.get("msgctxt")
        if c == "preferences":
            continue
        (ctx if c else plain).setdefault(mid, mstr)
    table = dict(ctx)
    table.update(plain)
    return "".join(f"{esc(k)}\t{esc(v)}\n" for k, v in sorted(table.items()) if k != v)


def main(argv):
    if len(argv) == 4 and argv[1] == "--check":
        want = build(argv[2])
        have = open(argv[3], encoding="utf-8").read()
        if want != have:
            print(f"{argv[3]} is not what {argv[2]} gives: run tools/l10n/po-to-table.py")
            return 1
        print(f"{argv[3]} matches {argv[2]} ({want.count(chr(10))} entries)")
        return 0
    if len(argv) != 3:
        print(__doc__)
        return 2
    text = build(argv[1])
    with open(argv[2], "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print(f"{argv[2]}: {text.count(chr(10))} entries, {len(text)} characters")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
