# P9m: the app in Italian (report and pull request description)

## 1. What the brief asked, and what is delivered

| Item | State |
|---|---|
| Language setting: system / English / Italiano, stored in `settings/app.json` key `language` | done |
| Android per-app language (`LocaleManager` on 33+, `locales_config.xml`); Android 10-12 wrap the context and recreate the activity | done (written, compiled in both flavours; not run on a phone) |
| Darktable's own text from darktable's `po/it.po`, never retranslated | done, see section 3 |
| App text in string resources with plurals | partly: lighttable, drawers, sheets, settings, first run, import sheet, processing settings, library messages. Darkroom screens and the rest are still English (section 4) |
| Written data, XMP, JSON, setting keys language independent | done: only display text goes through the tables; ids, keys and bindings are untouched (`LocalizedSchemaTest`) |
| English tests keep working | done: non-composable helpers fall back to English when no resources are set (`AppText.or`, `AppText.pluralOr`) |
| Italian screenshot tests | partly: settings. Lighttable with drawers, a darkroom module and the import parameters sheet are NOT done yet. Overflow is recorded to `it-overflow-*.txt`, not asserted |
| Check for missing `values-it` keys and mismatched format arguments | done: `tools/l10n/check-strings.py` (with `--self-test`), run in `p2a-app` |
| APK sizes before/after | done, section 5 |

## 2. How to reproduce
- `python3 -I tools/l10n/check-strings.py --self-test && python3 -I tools/l10n/check-strings.py`
- `python3 -I tools/l10n/po-to-table.py --check <upstream po/it.po> schema/l10n/it.tsv` (the workflow downloads the po at the pin)
- CI: `gh workflow run p2a-app --ref p9m-italian`, `gh workflow run apk-only --ref p9m-italian`.

## 3. Mechanism for darktable's text, and why
The engine has no NLS; the app receives English msgids from the engine and from the schema. `tools/l10n/po-to-table.py` compiles upstream `po/it.po` into `schema/l10n/it.tsv` (4977 entries, 435 KB, about 140 KB gzipped; `msgid TAB msgstr`). Dropped: the `preferences` context, plural forms, fuzzy and empty entries, entries equal to their msgid. A no-context entry wins over a context one. `Dt10n.tr(s)` looks up and returns `s` unchanged when unknown; `UiSchema.localized()` applies it to module names, aliases, control labels, tooltips, combo entries, button labels. Built-in preset and style names are translated at display only.
Why not libintl: smaller and safer on Android, no engine rebuild, `upstream/` untouched, deterministic; CI checks the table against upstream at the pin. Nothing in `upstream/` or `engine/` changed.

## 4. Translated and still English
Translated: language setting, settings screen, first run, lighttable (toolbar, drawers, sheets, collections, filters, delete and sync texts, strips), import sheet, processing settings, library messages (scan, rename, remove, duplicate, copy history, styles), module names, group tabs, darktable's labels and tooltips in the schema.
Still English (delivery order c and d not reached): darkroom screens' own texts (export screen, history, versions, copy/paste sheets, styles sheets, LUT files, layout editor, bar settings), `LighttablePage`/`LighttableHost` strings, notifications, `MainActivity`/`AppViewModel` messages, controller messages in `darkroom/*.kt` (masks, retouch, liquify, perspective), pure Kotlin modules (library, lpl, engine-api), and the lpl-ui add-on. Accessibility descriptions deliberately stay English because tests match on them. Dates and numbers keep darktable's formats.

## 5. Numbers
- Strings: 240 + 28 strings and 9 plurals in each of `values` and `values-it` (279 keys checked, 0 problems), plus darktable's 4977-entry table.
- APK (debug, arm64, from the apk-only releases; GitHub Actions x86_64 build): lpl 41,478,058 B before (main 1be67e39e04b) and 41,785,464 B after (a39f1c0057a4); plain 41,017,198 B before and 41,324,600 B after. About +307 KB each.

## 6. Surprises
`po/it.po` has `cancel` as "Cancellare" (a verb for the menu), so the buttons use an own resource "Annulla". Six msgids have several msgctxt readings; the table takes the no-context one. Android strips trailing spaces from resources, so sentence joints are made in code.

## 7. Open questions for the reviewer
1. Accept "Annulla" (own) over upstream's "Cancellare" for buttons?
2. Is display-only translation of built-in presets fine (stored names stay English)?
3. Android 10-12 recreate the activity on language change; accepted?
4. Merge the first part now, and the darkroom screens as a follow-up brief?
