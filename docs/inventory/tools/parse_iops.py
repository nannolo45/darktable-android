#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Extract processing-module parameters and GUI labels from darktable src/iop/*.c.
Usage: parse_iops.py <darktable-src-root> <out.json>
Reads the introspection annotations ($MIN/$MAX/$DEFAULT/$DESCRIPTION) of each
module's params struct, enum choice labels, and the labels used in gui_init
(notebook tabs, section labels, *_from_params widgets, explicit widgets)."""
import json, os, re, sys

root, out = sys.argv[1], sys.argv[2]
iopdir = os.path.join(root, "src", "iop")

def strip_block_comments(s):
    return re.sub(r"/\*.*?\*/", "", s, flags=re.S)

ENUM_RE = re.compile(r"typedef\s+enum\s+(\w+)?\s*\{(.*?)\}\s*(\w+)\s*;", re.S)
STRUCT_RE = re.compile(r"typedef\s+struct\s+(\w+)?\s*\{(.*?)\}\s*(dt_iop_\w+_params_t)\s*;", re.S)
ANN = {k: re.compile(r"\$" + k + r":\s*(\"[^\"]*\"|[^\s$]+)") for k in ("MIN", "MAX", "DEFAULT", "DESCRIPTION")}

def ann(line):
    d = {}
    for k, r in ANN.items():
        m = r.search(line)
        if m:
            d[k.lower()] = m.group(1).strip('"')
    return d

def parse_enums(src, enums):
    for m in ENUM_RE.finditer(src):
        name = m.group(3)
        vals = []
        for line in m.group(2).split("\n"):
            mm = re.match(r"\s*(\w+)\s*(=\s*[^,/]+)?,?\s*(//.*)?$", line)
            if not mm:
                continue
            a = ann(mm.group(3) or "")
            vals.append({"id": mm.group(1), "label": a.get("description")})
        enums[name] = vals

def func_body(src, header_re):
    m = re.search(header_re, src)
    if not m:
        return ""
    i = src.find("{", m.end() - 1)
    depth, j = 0, i
    while j < len(src):
        if src[j] == "{": depth += 1
        elif src[j] == "}":
            depth -= 1
            if depth == 0: break
        j += 1
    return src[i:j + 1]

STR = r'(?:N_|_|C_\(\s*"[^"]*"\s*,)\s*\(?\s*"((?:[^"\\]|\\.)*)"'

def main():
    # enums can live in shared headers too
    enums = {}
    for hdr in ("src/common/colorspaces.h", "src/common/iop_profile.h", "src/develop/blend.h",
                "src/common/interpolation.h", "src/iop/choleski.h", "src/common/dttypes.h",
                "src/common/illuminants.h", "src/common/chromatic_adaptation.h"):
        p = os.path.join(root, hdr)
        if os.path.exists(p):
            parse_enums(open(p, errors="replace").read(), enums)
    mods = []
    for fn in sorted(os.listdir(iopdir)):
        if not (fn.endswith(".c") or fn.endswith(".cc")):
            continue
        raw = open(os.path.join(iopdir, fn), errors="replace").read()
        src = strip_block_comments(raw)
        local_enums = dict(enums)
        parse_enums(src, local_enums)
        nosl = re.sub(r"^\s*//.*$", "", src, flags=re.M)
        nm = re.search(r"const\s+char\s*\*\s*name\s*\(\s*(void)?\s*\)\s*\{\s*return\s+(?:C_\(\s*\"[^\"]*\"\s*,\s*|_\()\s*\"([^\"]+)\"", nosl)
        if not nm:
            continue
        op = fn.rsplit(".", 1)[0]
        op = {"colorreconstruction": "colorreconstruct"}.get(op, op)
        mod = {"file": fn, "op": op, "name": nm.group(2)}
        fl = func_body(src, r"int\s+flags\s*\(\s*\)\s*\{")
        mod["deprecated"] = "IOP_FLAGS_DEPRECATED" in fl
        mod["hidden"] = "IOP_FLAGS_HIDDEN" in fl
        grp = func_body(src, r"int\s+default_group\s*\(\s*\)\s*\{")
        mod["groups"] = re.findall(r"IOP_GROUP_(\w+)", grp)
        al = re.search(r"aliases\s*\(\s*\)\s*\{\s*return\s+_\(\s*\"([^\"]*)\"", src)
        mod["aliases"] = al.group(1) if al else ""
        de = func_body(src, r"description\s*\(\s*(struct\s+)?dt_iop_module_t\s*\*\s*self\s*\)\s*\{")
        mod["description"] = re.findall(r'_\(\s*"((?:[^"\\]|\\.)*)"', de)
        params = []
        sm = STRUCT_RE.search(src)
        if sm:
            for line in sm.group(2).split("\n"):
                mm = re.match(r"\s*((?:const\s+)?[\w ]+?)\s+(\w+)\s*(\[[^\]]*\](?:\[[^\]]*\])*)?\s*;\s*(//.*)?$", line)
                if not mm:
                    continue
                typ, fname, arr, cmt = mm.groups()
                a = ann(cmt or "")
                p = {"field": fname, "type": typ.strip(), "array": arr or ""}
                p.update(a)
                if typ.strip() in local_enums:
                    p["choices"] = [[v["id"], v["label"] or v["id"]] for v in local_enums[typ.strip()]
                                    if not v["id"].endswith("_LAST") and not v["id"].endswith("_COUNT")]
                params.append(p)
        mod["params"] = params
        # GUI: whole file after gui_init start (helpers included)
        gi = src[src.find("void gui_init"):] if "void gui_init" in src else ""
        mod["from_params"] = re.findall(r"(\w+)_from_params\s*\(\s*\w+\s*,\s*(?:N_\(\s*)?\"([^\"]+)\"", gi)
        mod["notebook_tabs"] = re.findall(r"dt_ui_notebook_page\s*\([^,]+,\s*" + STR, gi)
        mod["sections"] = re.findall(r"dt_ui_section_label_new\s*\(\s*" + STR, gi)
        mod["buttons"] = re.findall(r"(?:dt_action_button_new|dt_iop_button_new|dt_iop_togglebutton_new)\s*\([^\"]*?" + STR, gi)
        mod["new_widgets"] = re.findall(r"dt_bauhaus_(slider|combobox|toggle)_new\w*\s*\([^;]*?" + STR, gi)
        mod["set_labels"] = re.findall(r"dt_bauhaus_widget_set_label\s*\([^,]+,\s*[^,]+,\s*" + STR, gi)
        mod["combo_items"] = re.findall(r"dt_bauhaus_combobox_add\w*\s*\([^,]+,\s*" + STR, gi)

        # manual widgets: track variable -> constructor/label/items through gui code
        mw = {}
        S1 = r'(?:N_|_|C_\(\s*"[^"]*"\s*,)\s*\(?\s*"((?:[^"\\]|\\.)*)"'
        for st in re.split(r";", gi):
            st = " ".join(st.split())
            m = re.search(r"([\w\->\.\[\]]+)\s*=\s*dt_bauhaus_slider_new_with_range\w*\s*\(\s*[^,]+,\s*([^,]+),\s*([^,]+),\s*([^,]+),\s*([^,]+),", st)
            if m:
                mw.setdefault(m.group(1), {})
                mw[m.group(1)].update(kind="slider", min=m.group(2).strip(), max=m.group(3).strip(), default=m.group(5).strip())
                continue
            m = re.search(r"DT_BAUHAUS_COMBOBOX_NEW_FULL\s*\(\s*([^,]+),\s*[^,]+,\s*([^,]+),\s*" + S1 + r"(.*)", st)
            if m:
                items = re.findall(S1, m.group(4))
                mw.setdefault(m.group(1).strip(), {}).update(kind="combobox", label=m.group(3), items=items if re.match(r"\s*\)?\s*,\s*NULL", m.group(4)) else items[1:])
                continue
            m = re.search(r"([\w\->\.\[\]]+)\s*=\s*dt_bauhaus_combobox_new_full\s*\(\s*[^,]+,\s*[^,]+,\s*" + S1, st)
            if m:
                mw.setdefault(m.group(1), {}).update(kind="combobox", label=m.group(2)); continue
            m = re.search(r"([\w\->\.\[\]]+)\s*=\s*dt_bauhaus_(combobox|toggle)_new\w*\s*\(", st)
            if m:
                mw.setdefault(m.group(1), {}).setdefault("kind", m.group(2)); continue
            m = re.search(r"dt_bauhaus_widget_set_label\s*\(\s*([\w\->\.\[\]]+)\s*,\s*[^,]+,\s*" + S1, st)
            if m and m.group(1) in mw:
                mw[m.group(1)]["label"] = m.group(2); continue
            m = re.search(r"dt_bauhaus_combobox_add\w*\s*\(\s*([\w\->\.\[\]]+)\s*,(?:\s*[^,\"]*,)*\s*" + S1, st)
            if m:
                mw.setdefault(m.group(1), {"kind": "combobox"}).setdefault("items", []).append(m.group(2)); continue
        mod["manual_widgets"] = [dict(var=k, **v) for k, v in mw.items() if v.get("label") or v.get("items")]
        mod["pickers"] = len(re.findall(r"dt_color_picker_new", gi))
        mods.append(mod)
    json.dump(mods, open(out, "w"), indent=1, ensure_ascii=False)
    print(len(mods), "modules")

main()
