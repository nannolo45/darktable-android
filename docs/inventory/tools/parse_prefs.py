#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""List every preference that darktable generates into the preferences dialog
from data/darktableconfig.xml.in (tab = prefs attr, section = section attr),
plus every other config key with a short description (shown elsewhere, e.g.
module preference menus). Usage: parse_prefs.py <dt-src-root> <out.json>"""
import json, re, sys, xml.etree.ElementTree as ET
root, out = sys.argv[1], sys.argv[2]
txt = open(root + "/data/darktableconfig.xml.in", encoding="utf-8").read()
txt = re.sub(r"<!DOCTYPE[^>]*>", "", txt)
txt = re.sub(r"&(\w+);", r"\1", txt)
t = ET.fromstring(txt)
res = []
for c in t.iter("dtconfig"):
    ty = c.find("type")
    d = {"name": (c.findtext("name") or "").strip(),
         "tab": c.get("prefs"), "section": c.get("section"),
         "restart": c.get("restart"), "capability": c.get("capability"),
         "default": (c.findtext("default") or "").strip(),
         "short": (c.findtext("shortdescription") or "").strip(),
         "long": re.sub(r"\s+", " ", (c.findtext("longdescription") or "").strip())}
    if ty is not None:
        en = ty.find("enum")
        if en is not None:
            d["type"] = "enum"; d["choices"] = [o.text for o in en.findall("option")]
        else:
            d["type"] = (ty.text or "").strip()
            for k in ("min", "max", "factor"):
                if ty.get(k) is not None: d[k] = ty.get(k)
    res.append(d)
tabs = [{"name": tb.get("name"), "title": tb.get("title"),
         "sections": [{"name": se.get("name"), "title": se.get("title")} for se in tb.findall("section")]}
        for tb in t.iter("dttab")]
json.dump({"tabs": tabs, "keys": res}, open(out, "w"), indent=1, ensure_ascii=False)
print(len(res), "keys;", sum(1 for r in res if r["tab"]), "in prefs dialog")
