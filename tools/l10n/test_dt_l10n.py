#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Unit tests of tools/l10n/dt-l10n.py (brief LANG): python3 -I tools/l10n/test_dt_l10n.py"""
import importlib.util
import os
import pathlib
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location("dt_l10n", os.path.join(HERE, "dt-l10n.py"))
L = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(L)

PO = r'''# a translator's comment
msgid ""
msgstr ""
"Content-Type: text/plain; charset=UTF-8\n"
"Plural-Forms: nplurals=2; plural=(n != 1);\n"

#: ../src/iop/exposure.c:10
msgid "exposure"
msgstr "Belichtung"

#: ../src/iop/exposure.c:20
msgctxt "section"
msgid "input"
msgstr "Eingang"

#: ../src/develop/blend_gui.c:30
msgid "input"
msgstr "Input"

#, fuzzy
msgid "fuzzy one"
msgstr "unsicher"

#, c-format
msgid "%d image"
msgid_plural "%d images"
msgstr[0] "%d Bild"
msgstr[1] "%d Bilder"

msgid "untranslated"
msgstr ""

msgid "same"
msgstr "same"

msgid ""
"two "
"lines\n"
"and a\ttab"
msgstr "zwei Zeilen\n"
"und\tTab"

#~ msgid "obsolete"
#~ msgstr "veraltet"

msgctxt "blendmode"
msgid "only with context"
msgstr "nur mit Kontext"
'''


class ParseTest(unittest.TestCase):
    def setUp(self):
        self.t = L.translations(L.parse(PO))

    def test_plain_and_context_are_separate_keys(self):
        self.assertEqual(self.t[("", "exposure")], "Belichtung")
        self.assertEqual(self.t[("section", "input")], "Eingang")
        self.assertEqual(self.t[("", "input")], "Input")
        self.assertEqual(self.t[("blendmode", "only with context")], "nur mit Kontext")
        self.assertNotIn(("", "only with context"), self.t)

    def test_fuzzy_obsolete_empty_and_header_are_skipped_as_gettext_does(self):
        self.assertNotIn(("", "fuzzy one"), self.t)
        self.assertNotIn(("", "obsolete"), self.t)
        self.assertNotIn(("", "untranslated"), self.t)
        self.assertNotIn(("", ""), self.t)

    def test_plural_entry_answers_its_msgid_with_the_first_form(self):
        # gettext("%d image") on a plural entry returns msgstr[0]
        self.assertEqual(self.t[("", "%d image")], "%d Bild")
        self.assertNotIn(("", "%d images"), self.t)

    def test_continued_lines_and_escapes(self):
        self.assertEqual(self.t[("", "two lines\nand a\ttab")], "zwei Zeilen\nund\tTab")

    def test_references_are_kept_per_entry(self):
        e = [x for x in L.parse(PO) if x.get("msgctxt") == "section"][0]
        self.assertEqual(e["refs"], ["../src/iop/exposure.c"])


class TablesTest(unittest.TestCase):
    def test_language_file_lines_follow_the_keys(self):
        pot = L.parse(PO)
        keys = L.used_keys(pot, {"exposure", "input", "same", "untranslated", "two lines\nand a\ttab", "only with context", "not darktable's"})
        # every context darktable has for a used msgid; strings that are not msgids are left out
        self.assertIn(("section", "input"), keys)
        self.assertIn(("", "input"), keys)
        self.assertIn(("blendmode", "only with context"), keys)
        self.assertNotIn(("", "not darktable's"), keys)
        kt = L.keys_text(keys)
        text = L.language_text("de", keys, L.keys_hash(kt), L.translations(pot))
        lines = text.split("\n")
        self.assertEqual(lines[0], f"# de {L.keys_hash(kt)}")
        self.assertEqual(len(lines) - 2, len(keys))
        got = dict(zip(keys, lines[1:]))
        self.assertEqual(got[("", "exposure")], "Belichtung")
        self.assertEqual(got[("section", "input")], "Eingang")
        self.assertEqual(got[("", "same")], "")          # equal to the msgid: not stored
        self.assertEqual(got[("", "untranslated")], "")
        self.assertEqual(got[("", "two lines\nand a\ttab")], "zwei Zeilen\\nund\\tTab")
        self.assertIn("\n\tinput\n", kt)          # the no-context key: an empty msgctxt

    def test_schema_contexts_come_from_the_modules_own_source(self):
        pot = L.parse(PO)
        schema = {"modules": {
            "exposure": {"name": "exposure", "controls": [{"kind": "section", "label": "input"}, {"kind": "slider", "label": "input"}]},
            "colorin": {"name": "colorin", "controls": [{"kind": "section", "label": "input"}]},
        }}
        got = L.schema_contexts(pot, schema)
        self.assertIn(("exposure", "section", "input", "section"), got)
        # exposure.c references only the section reading: any other use there is the section reading too
        self.assertIn(("exposure", "*", "input", "section"), got)
        # colorin.c references neither: no hint, the plain msgid
        self.assertFalse([g for g in got if g[0] == "colorin"])

    def test_names_and_tags(self):
        self.assertEqual(L.name_segments("_builtin_scene-referred default"), ["scene-referred default"])
        self.assertEqual(L.name_segments("_l10n_darktable|_l10n_camera styles|Pentax"), ["darktable", "camera styles", "Pentax"])
        self.assertEqual(L.name_segments("my preset"), [])
        self.assertEqual(L.android_tag("pt_BR"), "pt-BR")
        self.assertEqual(L.android_tag("sr@latin"), "sr-Latn")
        self.assertEqual(L.android_tag("en@truecase"), "en")
        self.assertEqual(L.android_tag("de"), "de")

    def test_kotlin_literals(self):
        got = L.kotlin_literals('a = Dt10n.tr("exposure") + "x \\"q\\"" + "${v} no" + "line\\n"')
        self.assertIn("exposure", got)
        self.assertIn('x "q"', got)
        self.assertIn("line\n", got)
        self.assertFalse([g for g in got if "${" in g])

    def test_the_committed_tables_agree_with_each_other(self):
        out = os.path.join(L.REPO, "schema", "l10n")
        kt = pathlib.Path(out, "keys.txt").read_text(encoding="utf-8")
        n = kt.count("\n")
        langs = [l.split("\t") for l in pathlib.Path(out, "languages.tsv").read_text(encoding="utf-8").splitlines()]
        self.assertEqual(len(langs), 38)  # English and 37 translations, as desktop
        for code, name, tag in langs:
            if code == "C":
                continue
            lines = pathlib.Path(out, f"{code}.txt").read_text(encoding="utf-8").split("\n")
            self.assertEqual(lines[0], f"# {code} {L.keys_hash(kt)}", code)
            self.assertEqual(len(lines) - 2, n, code)


if __name__ == "__main__":
    unittest.main(verbosity=1)
