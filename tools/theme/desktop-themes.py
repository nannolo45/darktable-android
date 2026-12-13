#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Owner, 13 Dec 2026 (X8b question 2): the "original darktable" skin. Its variants are desktop darktable's GTK themes
(preferences > general > theme). This script reads their CSS at the pinned commit (upstream/darktable/data/themes),
resolves every @define-color the way GTK 3 does (last definition wins, references resolved when used; shade() scales
lightness and saturation in HLS, alpha() scales the alpha), maps desktop's colour names to the app's tokens and writes
one override file per theme into app/ui-theme (original-<theme>-tokens.json), loaded on top of tokens.json.

The app's readability rule (TokensTest.checkContrast: 4.5:1 for every text on its surface) is kept: where desktop's own
pair is below it, the text is lifted towards white first, then the surface darkened, by the smallest step that reaches
4.5:1. Every such change is listed in the file's comment and printed, so a reviewer sees each difference from desktop.

  python3 -I tools/theme/desktop-themes.py [themes-dir] [--check]

--check: write nothing, exit 1 when a committed file differs from what the CSS gives.
"""
import colorsys
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "app", "ui-theme")

# desktop's theme list (preferences > general > theme lists data/themes/*.css). The darktable-icons* themes are not
# variants of their own: each imports darktable-icons.css (module group tabs drawn as icons) and then the colours of
# darktable / darktable-elegant-*, so they add no colours (see the report).
THEMES = [
    ("darktable", "darktable.css"),
    ("darktable-elegant-dark", "darktable-elegant-dark.css"),
    ("darktable-elegant-darker", "darktable-elegant-darker.css"),
    ("darktable-elegant-grey", "darktable-elegant-grey.css"),
    ("darktable-elegant-highcontrast", "darktable-elegant-highcontrast.css"),
]

NAMED = {"black": (0, 0, 0, 1.0), "white": (255, 255, 255, 1.0), "transparent": (0, 0, 0, 0.0)}


def read_defines(d, name, seen=None):
    """@define-color lines of [name] in order, its @import files first where they stand."""
    seen = seen if seen is not None else set()
    if name in seen:
        return []
    seen.add(name)
    path = os.path.join(d, name)
    if not os.path.isfile(path):
        return []
    text = re.sub(r"/\*.*?\*/", "", open(path, encoding="utf-8").read(), flags=re.S)
    out = []
    for m in re.finditer(r'@import\s+url\("([^"]+)"\)\s*;|@define-color\s+([\w-]+)\s+([^;]+);', text):
        if m.group(1):
            out += read_defines(d, m.group(1), seen)
        else:
            out.append((m.group(2), m.group(3).strip()))
    return out


class Colors:
    def __init__(self, defines):
        self.expr = {}
        for k, v in defines:
            self.expr[k] = v  # GTK: the last definition wins
        self.cache = {}

    def get(self, name):
        if name not in self.cache:
            if name not in self.expr:
                raise KeyError(name)
            self.cache[name] = self.parse(self.expr[name])
        return self.cache[name]

    def parse(self, s):
        s = s.strip()
        if s.startswith("@"):
            return self.get(s[1:])
        if s.startswith("#"):
            h = s[1:]
            if len(h) == 3:
                h = "".join(c * 2 for c in h)
            return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 1.0)
        if s in NAMED:
            return NAMED[s]
        m = re.fullmatch(r"(\w+)\((.*)\)", s, flags=re.S)
        if not m:
            raise ValueError("cannot read colour " + s)
        fn, args = m.group(1), split_args(m.group(2))
        if fn == "rgb":
            return tuple(float(a) for a in args) + (1.0,)
        if fn == "rgba":
            return tuple(float(a) for a in args[:3]) + (float(args[3]),)
        if fn == "shade":
            return shade(self.parse(args[0]), float(args[1]))
        if fn == "alpha":
            c = self.parse(args[0])
            return c[:3] + (max(0.0, min(1.0, c[3] * float(args[1]))),)
        if fn == "mix":
            a, b, f = self.parse(args[0]), self.parse(args[1]), float(args[2])
            return tuple(a[i] + (b[i] - a[i]) * f for i in range(4))
        raise ValueError("unknown colour function " + fn)


def split_args(s):
    out, depth, cur = [], 0, ""
    for ch in s:
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        if ch == "," and depth == 0:
            out.append(cur)
            cur = ""
        else:
            cur += ch
    out.append(cur)
    return [a.strip() for a in out]


def shade(c, k):
    """GTK 3 gtk_css_color_value shade: lightness and saturation times k in HLS, each clamped to 0..1."""
    h, l, s = colorsys.rgb_to_hls(c[0] / 255, c[1] / 255, c[2] / 255)
    l, s = max(0.0, min(1.0, l * k)), max(0.0, min(1.0, s * k))
    r, g, b = colorsys.hls_to_rgb(h, l, s)
    return (r * 255, g * 255, b * 255, c[3])


def hexa(c):
    r, g, b = (max(0, min(255, int(round(x)))) for x in c[:3])
    a = max(0, min(255, int(round(c[3] * 255))))
    return "#%02x%02x%02x" % (r, g, b) if a == 255 else "#%02x%02x%02x%02x" % (a, r, g, b)


def lum(c):
    def ch(v):
        v = v / 255
        return v / 12.92 if v <= 0.03928 else ((v + 0.055) / 1.055) ** 2.4
    return 0.2126 * ch(c[0]) + 0.7152 * ch(c[1]) + 0.0722 * ch(c[2])


def contrast(a, b):
    la, lb = lum(a), lum(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)


# desktop colour name (or a function of the resolved colours) -> token. Comments say where desktop uses the colour.
def mapping(c):
    g = c.get
    text_strong = g("field_selected_fg")
    bright = max([text_strong, g("graph_fg_active")], key=lum)
    return {
        "color.bg": g("bg_color"),                     # general background
        "color.panel": g("plugin_bg_color"),           # module (plugin) boxes
        "color.header": g("collapsible_bg_color"),     # section headers, collapsible boxes
        "color.moduleHeader": g("collapsible_bg_color"),
        "color.raised": g("collapsible_bg_color"),
        "color.banner": g("collapsible_bg_color"),
        "color.moduleGap": g("bg_color"),
        "color.border": g("border_color"),
        "color.surround": g("darkroom_bg_color"),      # "middle grey ... for all themes"
        "color.photoBackground": g("darkroom_bg_color"),
        "color.filmstrip": g("filmstrip_bg_color"),
        "color.selected": g("field_selected_bg"),
        "color.text": g("fg_color"),
        "color.textStrong": text_strong,
        "color.textBright": bright,
        "color.textMuted": g("plugin_label_color"),    # labels in modules
        "color.textDim": g("plugin_label_color"),
        "color.textDisabled": g("disabled_fg_color"),
        "color.sliderTrack": g("bauhaus_bg"),
        "color.sliderFill": g("bauhaus_fill"),
        "color.accent": g("graph_fg_active"),
        "color.accentPower": g("graph_fg_active"),
        "color.accentTab": g("fg_color"),
        "color.curveBg": g("graph_bg"),
        "color.curveGrid": g("graph_grid"),
        "color.curveLine": g("graph_fg"),
        "color.curveNode": g("graph_fg_active"),
        "color.curveNodeFill": g("graph_bg"),
        "color.curveHistogram": g("inset_histogram"),
        "color.curveRed": g("graph_red"),
        "color.curveGreen": g("graph_green"),
        "color.curveBlue": g("graph_blue"),
        "color.bandBg": g("graph_bg"),
        "color.bandGrid": g("graph_grid"),
        "color.bandCurve": g("graph_fg_active"),
        "color.bandCurveSecond": g("graph_overlay"),
        "color.bandNodeFill": g("graph_bg"),
        "color.bandNodeActive": g("graph_fg_active"),
        "color.bandBrush": g("graph_fg"),
        "color.bandMark": g("graph_fg_active"),
        "color.labelRed": g("colorlabel_red"),
        "color.labelYellow": g("colorlabel_yellow"),
        "color.labelGreen": g("colorlabel_green"),
        "color.labelBlue": g("colorlabel_blue"),
        "color.labelPurple": g("colorlabel_purple"),
        # the phone's empty thumbnail cell sits on the lighttable's ground (`bg`), a step lighter as in the darktable skin
        "color.thumbCell": shade(g("bg_color"), 1.15),
        "color.thumbCellDarkroom": shade(g("bg_color"), 1.4),
    }


# TokensTest.checkContrast's pairs (text token, surface token)
PAIRS = [
    ("color.text", "color.bg"), ("color.text", "color.panel"), ("color.text", "color.header"),
    ("color.textStrong", "color.header"), ("color.textStrong", "color.panel"),
    ("color.textBright", "color.selected"), ("color.textBright", "color.header"),
    ("color.textMuted", "color.bg"), ("color.textMuted", "color.panel"),
    ("color.textDim", "color.header"), ("color.textDim", "color.bg"),
    ("color.textStrong", "color.banner"),
    ("color.textStrong", "color.moduleHeader"), ("color.textMuted", "color.moduleHeader"),
    ("color.textBright", "color.bg"),
]
TARGET = 4.6  # a little over 4.5, so rounding to #rrggbb never drops below


def readable(t):
    """Lift text towards white, then darken surfaces, until every pair reaches TARGET. Returns the changes."""
    changes = []
    for _ in range(20):
        bad = [(a, b) for a, b in PAIRS if contrast(t[a], t[b]) < TARGET]
        if not bad:
            break
        for a, b in bad:
            if contrast(t[a], t[b]) >= TARGET:
                continue
            light_text = lum(t[a]) >= lum(t[b])
            before = t[a]
            k = 1.0
            while contrast(t[a], t[b]) < TARGET and k < 3.0:
                k += 0.005
                t[a] = toward(before, 255 if light_text else 0, k - 1.0)
            if t[a] != before:
                changes.append((a, hexa(before), hexa(t[a]), "text, for %s" % b))
            if contrast(t[a], t[b]) < TARGET:
                sb = t[b]
                f = 1.0
                while contrast(t[a], t[b]) < TARGET and f > 0.2:
                    f -= 0.005
                    t[b] = shade(sb, f) if light_text else shade(sb, 2 - f)
                changes.append((b, hexa(sb), hexa(t[b]), "surface, for %s" % a))
    for a, b in PAIRS:
        if contrast(t[a], t[b]) < 4.5:
            raise SystemExit("cannot make %s on %s readable" % (a, b))
    # one entry per token: first value -> last value
    merged = {}
    for tok, frm, to, why in changes:
        if tok in merged:
            merged[tok] = (merged[tok][0], to, merged[tok][2])
        else:
            merged[tok] = (frm, to, why)
    return [(k, v[0], hexa(t[k]), v[2]) for k, v in merged.items() if v[0] != hexa(t[k])]


def toward(c, target, f):
    f = max(0.0, min(1.0, f))
    return tuple(c[i] + (target - c[i]) * f for i in range(3)) + (c[3],)


def build(d):
    files = {}
    for key, css in THEMES:
        c = Colors(read_defines(d, css))
        t = mapping(c)
        changes = readable(t)
        note = ("Owner, 13 Dec 2026: the \"original darktable\" skin, variant %s (desktop's data/themes/%s at the pinned "
                "commit), written by tools/theme/desktop-themes.py: do not edit by hand. Desktop's colour names mapped to "
                "tokens; loaded on top of tokens.json (darktable's panels layout)." % (key, css))
        if changes:
            note += " Lifted for the app's 4.5:1 text rule (desktop -> here): " + "; ".join(
                "%s %s -> %s (%s)" % ch for ch in changes) + "."
        else:
            note += " Every text pair already reads at 4.5:1: desktop's colours unchanged."
        out = {"comment": note}
        for k in sorted(t):
            out[k] = hexa(t[k])
        files["original-%s-tokens.json" % key.replace("darktable-", "").replace("darktable", "classic")] = (out, changes, key)
    return files


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    d = args[0] if args else os.path.join(ROOT, "upstream", "darktable", "data", "themes")
    if not os.path.isfile(os.path.join(d, "darktable.css")):
        raise SystemExit("no darktable.css in %s (fetch the submodule: tools/fetch-darktable.sh)" % d)
    check = "--check" in sys.argv
    bad = 0
    for name, (obj, changes, key) in build(d).items():
        text = json.dumps(obj, indent=2) + "\n"
        path = os.path.join(OUT, name)
        print("%s (%s): %d tokens, %d lifted" % (name, key, len(obj) - 1, len(changes)))
        for ch in changes:
            print("   %s %s -> %s (%s)" % ch)
        if check:
            if not os.path.isfile(path) or open(path, encoding="utf-8").read() != text:
                print("   DIFFERS from the committed file")
                bad += 1
        else:
            open(path, "w", encoding="utf-8").write(text)
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
