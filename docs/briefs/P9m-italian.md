# P9m · the app in Italian (and ready for other languages)

Owner's request (6 Dec 2026): the app in Italian, both builds (plain and LPL). Decisions: the app follows the phone's language (Italian when the phone is Italian, English otherwise), with a language setting to override (system / English / Italiano). LightPhotoLibrary itself is not part of this.

## Two sources of text
1. **darktable's own text** (module names, section and control labels, combobox entries, tooltips, preset and style names shipped by darktable, error lines): darktable has an Italian translation (`po/it.po` upstream). The engine is built without NLS today (check `tools/build-engine-android.sh`; ENABLE_NLS / gettext / libintl). Use darktable's own translation, never retranslate it: either build the engine with NLS and libintl for Android (and set the language through the bridge at start-up and on change), or compile `it.po` at build time into a table the app applies to the strings it receives from the engine (keys = darktable's msgid, with its msgctxt). Pick what is smaller and safer, explain the choice, and keep `upstream/` untouched. Where the app shows text that comes from module schemas or `tools/layouts`, translate it through the same source. What stays English in Italian desktop darktable stays English here.
2. **The app's own text** (Compose screens, sheets, notes, messages built in Kotlin, notification texts, the about page, the LPL add-on module): today mostly literal strings in Kotlin. Move them to Android string resources (`res/values/strings.xml`, with plurals where counts appear: use `pluralStringResource` / `getQuantityString`; the app has a `Words.count` helper to replace where it makes plurals), and add `res/values-it/strings.xml`. Messages built in non-Compose code (AppLibrary notes, job lines) need a way to reach resources: choose one and apply it consistently. Keep darktable's vocabulary the Italian manual uses (lighttable, darkroom, film roll, collezioni, stili, ecc.): read the Italian user manual pages and `it.po` for the terms, and make the app's words agree with darktable's Italian ones.

## Language choice
- Default "system". Setting in settings (system / English / Italiano), applied with Android's per-app language (`AppCompatDelegate.setApplicationLocales` or `LocaleManager` on 33+; `locales_config.xml` in the manifest so Android's own per-app language page lists it), and passed to the engine's translation.
- Dates and numbers follow the chosen locale where the app formats them for display (never in XMP, sidecars, file names or the LPL contract).

## Must not change
- Anything written to disk or sent to LPL (XMP, JSON, file and folder names, setting keys, collection rule values): language-independent. Tests that look for English text keep working in English; add tests that run the same screens in Italian.
- Screenshot tests: keep the English ones; add a few Italian screenshots (lighttable with drawers, a module in the darkroom, the import parameters sheet, settings) and check them for cut-off text, since Italian strings are longer.

## Acceptance
- Rule check and unit/screenshot tests green (p2a-app), apk-only green, engine workflow green if `engine/` or the engine build changed. Short tests only.
- A lint-like check (script or test) that fails when a `values-it` string is missing for a key in `values` or the format arguments differ.
- Report `docs/experiments/P9m-italian-REPORT.md` as CLAUDE.md asks: what is translated, what stays English and why, how many strings, sizes of the APKs before / after.
- No personal data. Do not merge: the reviewer merges.
