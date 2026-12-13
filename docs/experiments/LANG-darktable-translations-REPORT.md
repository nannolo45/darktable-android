# LANG: darktable's interface languages (report and pull request description)

The owner approved "interface language: sure" (X8b report, question 1). The language setting now offers what
desktop's preferences › general › interface language offers. darktable's own text is shown in that language, from
darktable's own po files.

## 1. What was asked and what was delivered

| item | state |
|---|---|
| Language choice: system + every language darktable translates, with desktop's list and names, default system | **done**: settings › look › language (and setup step 1) is one row. It opens a list: "phone's language", then English and the 37 languages of `po/LINGUAS`, in desktop's order and with desktop's names ("Deutsch (de)", "Français (fr)", "English (en@truecase)", ...). Stored as `language` in settings/app.json; old values `system` / `en` / `it` keep their meaning |
| darktable's strings in the chosen language, matched by msgid/msgctxt as desktop | **done** for module names, module groups, control labels, section labels, combobox entries, tooltips, button labels, crop's aspects, built-in preset and shipped style names, blend modes, and the strings that already went through `Dt10n` (import sheet, print, map, collections and filters, ...). Contexts: see section 3. **Not translated**: the masks panel's own words and the other app screens (app text, section 4) |
| Compact, robust, lazily loaded; APK growth small and reported | **done**: build-time tool `tools/l10n/dt-l10n.py`. It keeps only the ~3000 msgids the app can show. One shared key file, one line-aligned file per language, and only the chosen language is read. APK: **+840 KB** (section 5) |
| App's own text falls back to English; Italian keeps its own; Android per-app language as before | **done**: Android resolves `values-it` for Italian and `values` (English) for everything else. Android 13+ uses `LocaleManager`; `locales_config.xml` lists all 38 tags, so Android's own "app languages" page offers them too. Android 10-12 wrap the context and recreate the activity, as in P9m |
| Tests | **done**: Python unit tests for the tool (`tools/l10n/test_dt_l10n.py`, 10 tests: plural forms, msgctxt, fuzzy/obsolete/empty skipped, line alignment, schema contexts, names). Kotlin `DarktableLanguagesTest` (7 tests: desktop's list, every language loads, de/fr lookups, contexts, schema context, parse fallback, phone locales). Robolectric screenshots of the darkroom module list in German and French (`LangDarktableTranslationsScreenshotTest`, one `setContent` each). `check-strings.py` passes |
| preferences-mapping row | **done**: "interface language" is now **a**; counts a 43, b 5, c 75, — 11 (`gen_mapping.py` updated) |

## 2. How to reproduce

```
# po files at the pin: the upstream submodule (po/LINGUAS, po/darktable.pot, po/*.po)
python3 -I tools/l10n/test_dt_l10n.py
python3 -I tools/l10n/dt-l10n.py check upstream/darktable/po        # 0 problems
python3 -I tools/l10n/check-strings.py                              # 0 problems
# regenerate (language names need iso-codes: Debian package iso-codes 4.16, unpacked; <share> = its usr/share)
python3 -I tools/l10n/dt-l10n.py build upstream/darktable/po --iso-codes <share>
python3 -I docs/experiments/X8b-results/gen_mapping.py > /tmp/m.md && diff /tmp/m.md docs/inventory/preferences-mapping.md
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=lang-darktable-translations
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=lang-darktable-translations
```

The p2a workflow downloads `po/LINGUAS`, `po/darktable.pot` and the 37 po files at the pin. It runs the tool's tests,
`dt-l10n.py check`, which fails if a table differs from its po file or if `languages.tsv` / `locales_config.xml` do
not list LINGUAS, and `check-strings.py`. If the app starts using a darktable msgid that is not in `keys.txt` yet, the
check prints a note but does not fail; that string stays English until the tables are rebuilt. This keeps parallel
branches from breaking each other.

CI on 3ac415b (rebased on main e68a6e6): p2a-app run 49173379044: 1370 tests, 0 failed, 0 errors, including
`LangModuleListGermanScreenshotTest`, `LangModuleListFrenchScreenshotTest`, `DarktableLanguagesTest` (7) and the translations
step. Only the final Publish step failed (a release push conflict, known). apk-only run 49173380947: success. An earlier
p2a run (49171211208) failed because the German test built the shared test schema in German, which broke 31 other tests,
and because a KDoc held `po/*.po`. Both are fixed in 2970342.

## 3. Mechanism, and why not the engine's gettext

- **Files** (`schema/l10n/`, packed into the schema jar like the schema itself):
  - `keys.txt`: `msgctxt TAB msgid` per line, 3024 keys.
  - `<code>.txt`: a header `# <code> <hash of keys.txt>`, then line i is the translation of key i, or empty.
  - `languages.tsv`: code, desktop's name, Android tag.
  - `contexts.tsv`: per-module contexts.
  - A language file made for other keys is rejected rather than shown wrong.
- **Which msgids**:
  - every string of `schema/ui-schema.json`, `builtin-layouts.json` and `module-names.json`;
  - every segment of `docs/inventory/data/all_actions.txt` (desktop's action tree, which holds every built-in preset and shipped style name);
  - every string literal of the app's Kotlin sources.
  - Only strings that are msgids of `darktable.pot` are kept, with **every** context darktable has for them.
- **gettext semantics**: fuzzy, obsolete (`#~`) and empty translations are skipped. A plural entry answers its msgid with `msgstr[0]`, as `gettext()` does. A translation equal to its msgid is not stored, since the lookup returns the msgid anyway.
- **Contexts**:
  - `Dt10n.tr(s, ctx)` is `C_(ctx, s)`; it falls back to the plain msgid when the context is missing.
  - Fixed contexts: module names use `modulename` (desktop's `name()` for sharpen and white balance), group tabs `modulegroup`, blend modes `blendmode`.
  - The schema lost its contexts, because the engine has no NLS and `Q_` strips them. The tool recovers them from the po references: for a string of module `op`, it takes the context whose `#:` references include `src/iop/<op>.c` or its introspection file. Section labels prefer `section`.
  - This gives 24 hints, for example `colorout`: `saturation` → `rendering intent`, `exposure` section `input` → `section`, `channelmixer` `gray` → `channelmixer`.
  - A msgid that darktable only has with contexts is also answered without one, with its first non-`preferences` context. This is what P9m did.
- **Blend modes**: the app showed engine names such as "rgb red". It now shows desktop's names from `blend_gui.c` ("RGB red channel", ...), translated with the `blendmode` context.
- **Why not the engine's gettext**: the engine is built without NLS, so libintl would mean rebuilding it for Android with NLS and shipping 37 `.mo` files of the whole catalogue: 37 × all 6773 msgids, against about 3000 here. It would also only cover strings the engine translates itself. The schema is extracted once, offline and in English, and the app shows most labels from it, so the lookup has to happen in the app anyway. Nothing in `upstream/` or `engine/` changed.
- **Phone language → table** (`Dt10n.resolve`): as gettext with `LANGUAGE=ll_CC`, try `ll_CC`, then `ll`. Added on top:
  - sr + Latn → sr@latin;
  - zh + Hans/Hant → zh_CN / zh_TW;
  - iw → he, no → nb;
  - a language that darktable has under a single region (ko → ko_KR).
- **English "truecase"**: it shares the Android tag `en` with English. The stored key tells them apart.

## 4. Translated and not translated

- **Translated** (darktable's text, all 37 languages):
  - module names, module group tabs, module search aliases;
  - every label, section, combobox entry, tooltip and button of the control schema;
  - crop's aspect names;
  - built-in preset and shipped style names;
  - blend modes;
  - the darktable-labelled rows that already went through `Dt10n` (import parameters, print settings, map thumbnails, collection and filter properties, sort keys, metadata fields, paste and style modes, snapshots and history module names, the presets manager's module names);
  - the language row's own title ("interface language", desktop's msgid).
- **Coverage depends on darktable's translators**: German has 2840 of the 3024 keys translated, French 2897, Japanese 2844, Italian 2512. Galician has 171, Thai 135, Portuguese (PT) 617. Desktop shows the same English leftovers.
- **Not translated** (the app's own text, English for every language except Italian, as asked):
  - the masks panel ("blend mode", "opacity", mask modes and combine modes are app strings there);
  - history, export, the layout editor, settings and setup.
- Accessibility descriptions stay English on purpose: tests match on them.
- Language names follow Debian's iso-codes 4.16. Desktop uses whatever iso-codes its build finds, so a name may differ slightly in spelling. One example from iso-codes itself: "Bokmål, Norwegian (nb)".

## 5. Numbers

- Tables: 3024 keys and 37 languages, 3,308,786 bytes raw; 980,691 bytes deflated in the APK (40 entries).
- The table they replace, Italian `it.tsv` with all 4977 Italian entries, was 140,577 bytes deflated.
- The X8b estimate for whole catalogues was ~16 MB raw / 5 MB compressed.
- APK (apk-only release `dt-android-<sha>`, debug arm64, GitHub Actions x86_64 build): `dt-android-arm64-v8a.apk` is 55,645,211 B. The l10n entries account for +840 KB over the Italian table. No apk-only release exists at main's commit, so the total before/after is not given; the entry sizes come from `unzip -lv` of this APK.
- Memory: only the chosen language is loaded, about 3000 strings.

## 6. Surprises in upstream

- `src/common/darktable.h`: `NC_` is redefined as `"ctx|string"`, and bauhaus applies `Q_` to labels (`src/bauhaus/bauhaus.c`, `dt_bauhaus_widget_set_label` and `dt_bauhaus_combobox_add_*`). An engine without NLS therefore hands out labels with the context already stripped. That is why the contexts had to be recovered from the po references.
- `src/common/l10n.c` `_dt_get_language_names`: desktop names a language in that language, from iso-codes' `iso_639-2` domain, and appends the code. "English" (C) has no code. The sort is `g_utf8_casefold` + `strcmp`, so names in non-Latin scripts come last; the app keeps that order.
- `po/darktable.pot` has 81 msgids that the app uses with more than one context. Only a few translate differently. For example, German has "Schärfen" (`modulename`) and "schärfen" (atrous preset) for `sharpen`.

## 7. Open questions for the reviewer

1. The tables are generated files committed under `schema/l10n` (3.3 MB of text), checked by CI against upstream at the pin. P9m's `it.tsv` set the precedent. The alternative is generating them in Gradle from the submodule, which CI does not check out. Is the committed form fine?
2. A new darktable msgid in the app's code only produces a note in CI, not a failure, until someone runs `dt-l10n.py build`. Should that be a failure?
3. Blend mode names now follow desktop ("RGB red channel" instead of "rgb red") in English as well.
4. The language list is long (39 rows) and uses the settings list sheet. Desktop uses a dropdown.
