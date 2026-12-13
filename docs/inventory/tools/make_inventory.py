#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Build docs/inventory/desktop-ui-inventory.md from the data files in
docs/inventory/data (extracted from darktable's source and from the running
GUI) plus the hand-written notes below.
Usage: make_inventory.py <docs/inventory dir>"""
import json, os, re, sys

D = sys.argv[1]
data = lambda f: os.path.join(D, "data", f)
SHOTS = os.path.join(D, "screenshots")
iops = json.load(open(data("iops.json")))
libw = json.load(open(data("libs.json")))
prefs = json.load(open(data("prefs.json")))
PK = {k["name"]: k for k in prefs["keys"]}

# ---------------------------------------------------------------- actions
ACT = []  # (path, type)
for line in open(data("all_actions.txt"), encoding="utf-8"):
    line = line.rstrip("\n")
    m = re.match(r"(.*?)\s+(\*\s+)?(\d+)$", line)
    if m:
        ACT.append((m.group(1).strip(), int(m.group(3))))

TYPES = {3: "utility module", 4: "processing module", 6: "section", 9: "command (shortcut/menu)",
         10: "preset", 11: "fallback", 14: "graph / curve editor", 18: "toggle button",
         22: "combobox", 23: "slider", 24: "text entry", 25: "slider (mask tool)",
         26: "combobox (mask tool)", 27: "combobox (brush)", 28: "color picker",
         29: "button", 30: "checkbox", 31: "notebook tabs", 33: "color picker",
         35: "channel tabs", 36: "levels graph", 37: "channel tabs", 38: "channel tabs",
         39: "graph / curve editor", 40: "channel tabs", 41: "graph / curve editor",
         43: "channel tabs", 49: "graph / curve editor", 51: "navigation", 52: "overlay toggle",
         53: "command", 54: "command", 55: "command", 56: "navigation", 57: "toggle",
         58: "preview command", 59: "notebook tabs", 60: "filter rule", 61: "filter rule",
         62: "color label", 63: "rating", 64: "command"}
for t in (32, 34, 42, 44, 45, 46, 47, 48, 50):
    TYPES[t] = "notebook tabs"

def tname(t):
    return TYPES.get(t, "widget (type %d)" % t)

def esc(s):
    return str(s).replace("|", "\\|").replace("\n", " ").strip()

def shot(name, alt=None, width=None):
    f = name + ".png"
    if not os.path.exists(os.path.join(SHOTS, f)):
        return ""
    return "![%s](screenshots/%s)" % (alt or name, f)

def shots(*names):
    out = [shot(n) for n in names]
    return "\n".join(o for o in out if o) + "\n"

def table(rows, cols=("Control", "Type", "Choices / range", "Default", "Phone app")):
    out = ["| " + " | ".join(cols) + " |", "|" + "---|" * len(cols)]
    for r in rows:
        r = list(r) + [""] * (len(cols) - len(r))
        out.append("| " + " | ".join(esc(c) for c in r) + " |")
    return "\n".join(out) + "\n"

def clean_num(v):
    if v is None:
        return ""
    v = v.strip()
    m = re.search(r'dt_confgen_get\w*\("([^"]+)"', v)
    if m:
        k = PK.get(m.group(1), {})
        if "DT_MIN" in v:
            return k.get("min", "")
        if "DT_MAX" in v:
            return k.get("max", "")
        return k.get("default", "")
    m = re.search(r'dt_conf_get\w*\("([^"]+)"', v)
    if m:
        return PK.get(m.group(1), {}).get("default", "")
    v = re.sub(r"(?<=[\d.])[fF]$", "", v)
    v = re.sub(r"^(-?\d+)\.$", r"\1", v)
    return v

# ----------------------------------------------------------------- libs
def lib_widget_index(files):
    idx = {}
    for f in files:
        for w in libw.get(f, []):
            if w.get("label"):
                idx.setdefault(w["label"], w)
    return idx

def conf_default(key):
    k = PK.get(key)
    if not k:
        return "", ""
    ch = "; ".join(k.get("choices") or [])
    rng = ""
    if k.get("min") or k.get("max"):
        rng = "%s .. %s" % (k.get("min", ""), k.get("max", ""))
    return (ch or rng), k.get("default", "")

def action_rows(prefix, idx=None, notes=None, skip=()):
    """rows for every action below prefix/ (one level or more)"""
    rows, presets = [], []
    notes = notes or {}
    for path, t in ACT:
        if not path.startswith(prefix + "/"):
            continue
        rel = path[len(prefix) + 1:]
        if any(rel.startswith(s) for s in skip):
            continue
        if "/preset/" in "/" + rel + "/" and t == 10:
            presets.append(rel.split("/preset/")[-1].replace("_builtin_", ""))
            continue
        if t == 10:
            presets.append(rel.replace("preset/", "").replace("_builtin_", ""))
            continue
        if t == 6 or t == 3:
            continue
        label = rel.split("/")[-1]
        ch, df = "", ""
        if idx is not None:
            w = idx.get(label)
            mm = re.match(r"(format|storage)/([^/]+)/", rel)
            if mm:
                stem = {"jpegxl": "jxl", "gallery": "gallery", "latex": "latex"}.get(mm.group(2), mm.group(2))
                cand = [f for f in libw if f.startswith("src/imageio/%s/%s." % (mm.group(1), stem))]
                w = lib_widget_index(cand).get(label) if cand else None
            if w:
                if w.get("items"):
                    ch = "; ".join(w["items"])
                if w.get("kind") == "slider":
                    ch = "%s .. %s" % (clean_num(w.get("min")), clean_num(w.get("max")))
                    df = clean_num(w.get("default"))
                if w.get("confkey"):
                    c2, df = conf_default(w["confkey"])
                    ch = c2 if (w.get("kind") == "slider" or not ch) else ch
        if rel in notes:
            n = notes[rel]
            ch = n[0] if len(n) > 0 and n[0] is not None else ch
            df = n[1] if len(n) > 1 and n[1] is not None else df
        rows.append((rel.replace("@<", " / "), tname(t), ch, df))
    return rows, presets

def lib_section(title, libid, shotnames, files=(), notes=None, intro="", extra_rows=(), skip=()):
    out = ["### %s\n" % title]
    if intro:
        out.append(intro + "\n")
    s = shots(*shotnames)
    if s.strip():
        out.append(s)
    idx = lib_widget_index(files)
    rows, presets = action_rows("lib/" + libid, idx, notes, skip)
    rows = list(extra_rows) + rows
    if rows:
        out.append(table(rows))
    if presets:
        out.append("Built-in presets: " + ", ".join(sorted(set(presets))) + "\n")
    return "\n".join(out) + "\n"

# ---------------------------------------------------------------- modules
GROUPS = {"BASIC": "base", "TONE": "tone", "COLOR": "color", "CORRECT": "correct",
          "EFFECT": "effect", "TECHNICAL": "technical", "GRADING": "grading",
          "EFFECTS": "effects", "REPAIR": "repair", "SHARPNESS": "sharpness"}

def choice_label(p, val):
    for cid, lab in p.get("choices", []):
        if cid == val:
            return lab
    return val

def module_section(m):
    op = m["op"]
    out = []
    flag = " (deprecated)" if m["deprecated"] else ""
    out.append("### %s%s\n" % (m["name"], flag))
    meta = ["internal name `%s`" % op, "source `src/iop/%s`" % m["file"]]
    if m["groups"]:
        meta.append("default groups: " + ", ".join(GROUPS.get(g, g.lower()) for g in m["groups"]))
    if m["aliases"]:
        meta.append("search aliases: " + m["aliases"].replace("|", ", "))
    out.append("; ".join(meta) + "\n")
    if m["description"]:
        d = [x.replace("\\n", " ").strip() for x in m["description"]]
        out.append("> " + d[0] + ("  \n> purpose: %s; input: %s; process: %s; output: %s" % tuple(d[1:5]) if len(d) >= 5 else "") + "\n")
    if m["deprecated"]:
        out.append("*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*\n")
    s = shot("iop_" + op, m["name"])
    if s:
        out.append(s + "\n")
    if m["notebook_tabs"]:
        out.append("Tabs: " + ", ".join(m["notebook_tabs"]) + "\n")
    if m["sections"]:
        out.append("Section headings: " + ", ".join(dict.fromkeys(m["sections"])) + "\n")
    # params by label
    plab = {}
    for p in m["params"]:
        lab = p.get("description") or p["field"].replace("_", " ")
        plab.setdefault(lab, p)
    mw = {w["label"]: w for w in m.get("manual_widgets", []) if w.get("label")}
    rows, presets, used = [], [], set()
    for path, t in ACT:
        if not path.startswith("iop/%s/" % op):
            continue
        rel = path[len("iop/%s/" % op):]
        if t == 10:
            presets.append(rel.replace("preset/", "").replace("_builtin_", ""))
            continue
        if t in (6, 4):
            continue
        label = rel.split("/")[-1]
        ch = df = ""
        p = None
        if "/" in rel:
            key = re.sub(r"[ /-]", "_", rel.lower())
            for q in m["params"]:
                if q["field"].lower() == key:
                    p = q; break
        if p is None:
            p = plab.get(label)
        if p is None:
            # from_params widgets keep their field name as action label when no description
            for q in m["params"]:
                if q["field"] == label or q["field"].replace("_", " ") == label:
                    p = q; break
        if p is not None:
            used.add(p["field"])
            if p.get("choices"):
                labs = [lab for cid, lab in p["choices"] if lab != cid]
                ch = "; ".join(labs)
                df = choice_label(p, p.get("default", ""))
            elif p["type"] in ("gboolean", "bool"):
                ch = "on / off"
                df = {"TRUE": "on", "FALSE": "off"}.get(p.get("default", ""), p.get("default", ""))
            else:
                if p.get("min") or p.get("max"):
                    ch = "%s .. %s" % (clean_num(p.get("min")), clean_num(p.get("max")))
                df = clean_num(p.get("default"))
        w = mw.get(label)
        if w is not None and not ch:
            if w.get("items"):
                ch = "; ".join(w["items"])
            elif w.get("kind") == "slider":
                ch = "%s .. %s" % (clean_num(w.get("min")), clean_num(w.get("max")))
                df = clean_num(w.get("default"))
        rows.append((rel.replace("@<", " / "), tname(t), ch, df))
    if rows:
        out.append(table(rows))
    other = [p["field"] for p in m["params"] if p["field"] not in used]
    if other:
        out.append("<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>\n\n`" + "`, `".join(other) + "`\n</details>\n")
    if presets:
        out.append("Built-in presets: " + ", ".join(sorted(set(presets))) + "\n")
    return "\n".join(out) + "\n"

# ------------------------------------------------------------ preferences
def pref_rows(keys):
    rows = []
    for k in keys:
        ch = "; ".join(k.get("choices") or [])
        if not ch and (k.get("min") or k.get("max")):
            ch = "%s .. %s" % (k.get("min", ""), k.get("max", ""))
        typ = {"bool": "checkbox", "enum": "combobox", "int": "spin / number", "float": "spin / number",
               "string": "text entry", "dir": "folder chooser", "longstring": "text entry"}.get(k.get("type"), k.get("type", ""))
        k["long"] = k["long"].replace("\\n", " ")
        note = k["long"][:220] + ("..." if len(k["long"]) > 220 else "")
        if k.get("restart"):
            note = "(restart) " + note
        rows.append((k["short"] or k["name"], typ, ch, k["default"], "", note + " [`%s`]" % k["name"]))
    return rows

def prefs_tab(tab):
    out = []
    for se in tab["sections"]:
        if se["name"] == "cldevices":
            out.append("#### %s\n\nOne row per detected OpenCL device (built at runtime): device enable, headroom; none on this headless build.\n" % se["title"])
            continue
        if not se["name"]:
            keys = [k for k in prefs["keys"] if k["tab"] == tab["name"] and k["section"] in (None, "general")]
        elif se["name"] == "general":
            keys = [k for k in prefs["keys"] if k["section"] == "general" and k["tab"] == tab["name"]]
        else:
            keys = [k for k in prefs["keys"] if k["section"] == se["name"]]
        out.append("#### %s\n" % se["title"])
        out.append(table(pref_rows(keys), ("Option", "Type", "Choices / range", "Default", "Phone app", "Notes [config key]")))
    return "\n".join(out)

# --------------------------------------------------------------- writing
def main():
    hand = open(os.path.join(D, "tools", "inventory_text.md"), encoding="utf-8").read()
    parts = re.split(r"^@@(\w+)(?:\s+(.*))?$", hand, flags=re.M)
    # parts: [text, cmd, arg, text, cmd, arg, text ...]
    out = [parts[0]]
    for i in range(1, len(parts), 3):
        cmd, arg, txt = parts[i], (parts[i + 1] or "").strip(), parts[i + 2]
        if cmd == "LIB":
            a = json.loads(arg)
            notes = {k: tuple(v) for k, v in a.get("notes", {}).items()}
            out.append(lib_section(a["title"], a["id"], a.get("shots", []), a.get("files", []), notes,
                                   a.get("intro", ""), [tuple(r) for r in a.get("rows", [])], a.get("skip", [])))
        elif cmd == "ACTIONS":
            a = json.loads(arg)
            idx = lib_widget_index(a.get("files", []))
            rows, presets = action_rows(a["prefix"], idx, {k: tuple(v) for k, v in a.get("notes", {}).items()}, a.get("skip", []))
            out.append(table(rows))
        elif cmd == "MODULES":
            mods = sorted((m for m in iops if not m["hidden"] and m["op"] != "useless"),
                          key=lambda m: (m["deprecated"], m["name"].lower()))
            idxl = []
            for m in mods:
                anchor = re.sub(r"[^a-z0-9 -]", "", m["name"].lower() + (" deprecated" if m["deprecated"] else "")).replace(" ", "-")
                idxl.append("[%s](#%s)%s" % (m["name"], anchor, " (deprecated)" if m["deprecated"] else ""))
            out.append("Module index (%d visible + deprecated): " % len(mods) + " · ".join(idxl) + "\n\n")
            for m in mods:
                out.append(module_section(m))
        elif cmd == "HIDDENMODULES":
            hid = [m for m in iops if m["hidden"]]
            out.append(table([(m["name"], "`%s`" % m["op"], "internal/hidden pipeline module, no GUI") for m in hid],
                             ("Module", "Internal name", "Notes")))
        elif cmd == "PREFTAB":
            tab = [t for t in prefs["tabs"] if t["name"] == arg][0]
            out.append(prefs_tab(tab))
        elif cmd == "SHORTCUTS":
            rows = []
            for line in open(data("shortcutsrc.defaults"), encoding="utf-8"):
                line = line.strip()
                if "=" not in line:
                    continue
                k, a = line.split("=", 1)
                rows.append((k.replace(";", " + "), a.replace(";", " → ")))
            out.append(table(rows, ("Default key / mouse", "Action → element/effect", "Phone app")))
        elif cmd == "COUNT":
            n = len([f for f in os.listdir(SHOTS) if f.endswith(".png")])
            out.append(str(n))
        out.append(txt)
    md = "".join(out)
    md = md.replace("{{COUNT}}", str(len([f for f in os.listdir(SHOTS) if f.endswith(".png")])))
    open(os.path.join(D, "desktop-ui-inventory.md"), "w", encoding="utf-8").write(md)
    print("written", len(md), "bytes")

main()
