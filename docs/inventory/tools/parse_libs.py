#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Extract labelled bauhaus widgets (combobox items, slider ranges) and
config-backed widgets (dt_gui_preferences_*) from darktable's utility modules,
export formats/storages, views and blend GUI.
Usage: parse_libs.py <dt-src-root> <out.json>"""
import json, os, re, sys
root, out = sys.argv[1], sys.argv[2]
S1 = r'(?:N_|_|C_\(\s*"[^"]*"\s*,)\s*\(?\s*"((?:[^"\\]|\\.)*)"'
dirs = ["src/libs", "src/libs/tools", "src/libs/filters", "src/imageio/format",
        "src/imageio/storage", "src/views", "src/develop", "src/gui"]
res = {}
for d in dirs:
    for fn in sorted(os.listdir(os.path.join(root, d))):
        if not fn.endswith((".c", ".cc")):
            continue
        if d == "src/develop" and not fn.startswith("blend"):
            continue
        if d == "src/gui" and fn not in ("preferences.c", "gtk.c", "presets.c", "styles_dialog.c", "hist_dialog.c", "guides.c", "import_metadata.c"):
            continue
        src = re.sub(r"/\*.*?\*/", "", open(os.path.join(root, d, fn), errors="replace").read(), flags=re.S)
        mw, order = {}, []
        def get(k):
            if k not in mw:
                mw[k] = {}; order.append(k)
            return mw[k]
        for st in re.split(r";", src):
            st = " ".join(st.split())
            m = re.search(r"([\w\->\.\[\]]+)\s*=\s*dt_bauhaus_slider_new_with_range\w*\s*\(", st)
            if m and "dt_confgen_get" in st:
                k = re.search(r'dt_confgen_get\w*\s*\(\s*"([^"]+)"', st)
                get(m.group(1)).update(kind="slider", confkey=k.group(1)); continue
            m = re.search(r"([\w\->\.\[\]]+)\s*=\s*dt_bauhaus_slider_new_with_range\w*\s*\(\s*[^,]+,\s*([^,]+),\s*([^,]+),\s*([^,]+),\s*([^,]+),", st)
            if m:
                get(m.group(1)).update(kind="slider", min=m.group(2).strip(), max=m.group(3).strip(), default=m.group(5).strip()); continue
            m = re.search(r"DT_BAUHAUS_COMBOBOX_NEW_FULL\s*\(\s*([^,]+),\s*[^,]+,\s*([^,]+),\s*" + S1 + r"(.*)", st)
            if m:
                items = re.findall(S1, m.group(4))
                get(m.group(1).strip()).update(kind="combobox", label=m.group(3), items=items if re.match(r"\s*\)?\s*,\s*NULL", m.group(4)) else items[1:]); continue
            m = re.search(r"([\w\->\.\[\]]+)\s*=\s*dt_bauhaus_combobox_new_full\s*\(\s*[^,]+,\s*[^,]+,\s*" + S1, st)
            if m:
                get(m.group(1)).update(kind="combobox", label=m.group(2)); continue
            m = re.search(r"([\w\->\.\[\]]+)\s*=\s*dt_gui_preferences_(\w+)\s*\([^\"]*\"([^\"]+)\"", st)
            if m:
                get(m.group(1)).update(kind="pref-" + m.group(2), confkey=m.group(3)); continue
            m = re.search(r"dt_bauhaus_widget_set_label\s*\(\s*([\w\->\.\[\]]+)\s*,\s*[^,]+,\s*" + S1, st)
            if m:
                get(m.group(1))["label"] = m.group(2); continue
            m = re.search(r"dt_bauhaus_combobox_add\w*\s*\(\s*([\w\->\.\[\]]+)\s*,(?:\s*[^,\"]*,)*\s*" + S1, st)
            if m:
                w = get(m.group(1)); w.setdefault("kind", "combobox"); w.setdefault("items", []).append(m.group(2)); continue
        ws = [dict(var=k, **mw[k]) for k in order if mw[k].get("label") or mw[k].get("items") or mw[k].get("confkey")]
        if ws:
            res[os.path.join(d, fn)] = ws
json.dump(res, open(out, "w"), indent=1, ensure_ascii=False)
print(sum(len(v) for v in res.values()), "widgets in", len(res), "files")
