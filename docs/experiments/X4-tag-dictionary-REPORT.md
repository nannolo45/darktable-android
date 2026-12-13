# X4: tag dictionary (pull request description)

Branch `x4-tag-dictionary`, based on `main` at 83b560c. Gap list section X4. Behaviour reference: darktable manual,
module reference › utility modules › shared › tagging. Inventory: `docs/inventory/desktop-ui-inventory.md` "tagging"
(lighttable and darkroom).

## 1. What was asked and what was delivered

| Item | State | Notes |
|---|---|---|
| Full-screen "tag dictionary" page from the tagging module | done | The tagging module has a tag icon in its header and a "tag dictionary…" button next to "new tag…". The page has a back button, a search line, and these toggles: list / tree, sort by name / count, darktable tags, and hide path (list view only). Each row shows a photo count and a mark for the acted-on photos: ✓ when all of them carry the tag, – when some do. |
| Tap attaches, or detaches when every photo has the tag | done | **Differs from desktop:** desktop selects on a single click and attaches on a double-click, with separate attach and detach buttons. On a phone one tap toggles. With no photo selected, a tap opens the tag's sheet instead. |
| Long press sheet: rename, delete tag / delete with sub-tags (asks first, with the photo count), category, private, synonyms, create sub-tag | done | The sheet also has "attach to / detach from n photos" and, on a path step that is not a tag yet, "set as a tag". Rename changes the tag and all its sub-tags, as desktop's "change path…" does. It refuses an empty step, a darktable tag, or a name that exists already (desktop's "aborting" rule). |
| Search over all tags | done | Every word must appear in the path or in a synonym. Typing a name that does not exist offers "create tag … and attach it"; the keyboard's Done key does the same, like Enter in desktop's entry. |
| Desktop "suggestions" | not done | Desktop's own manual warns that suggestions are slow. Left for later. |
| Desktop "go to tag collection", "copy to clipboard / entry" | not done | Not in the brief. |
| Import / export of tag files | done | Uses Android's file pickers. The format follows `dt_tag_import` / `dt_tag_export` in `src/common/tags.c` exactly: tabs per level, `[category]`, `{synonym}`, `~` for a step that is not a tag, darktable's path order. The default export name is `darktable_tags_YYYYMMDD_HHMM.txt`. Two deliberate differences from desktop: blank lines are skipped, and `darktable|` tags are not imported (see section 4). |
| Rename / delete rewrite every affected photo's XMP | done | Goes through `dtb_metadata_set` (darktable's XMP writer). darktable's own tags stay. RAW files are only read. A sidecar that fails the version guard is never rewritten: the photo keeps its tags, and the page says how many photos did. The photo open in the darkroom is written through its session and stays open. |
| Category / private / synonyms stored with the library data | done | New table `tag_dict` in the library index. It holds tags without photos (created, imported, or attached once) and their flags and synonyms. |
| Export honours private and synonyms (X1 flags) | done, bridge work | New bridge call `dtb_tag_properties_set`, plus `dtb_tag_properties` to read back. It writes the whole set into darktable's `data.tags`, so darktable's own `dt_tag_get_list_export` applies them. Categories are never exported as keywords. Private tags are exported only with "private tags", synonyms only with "synonyms". The app sends the set whenever it changes and each time the engine becomes ready. Tested by C72. |
| Tagging in the darkroom | done | A "tagging…" entry in the darkroom's photo menu (⋮), in the plain layout and in the l1 file menu, opens the same page for the open photo. This fits the existing layout better than a new panel. A photo that is not in the library index opens the page with no photo to act on, so its tags cannot be overwritten. |
| Strings with Italian twins | done | New files `x4_strings.xml` in `darkroom` and `app-engine`, each with a `values-it` twin. `check-strings.py`: 1150 strings, 0 problems. |
| Unit tests and screenshot tests | done | `X4TagDictionaryTest` has 12 tests (library, JVM). `X4TagDictionaryScreenshotTest` has 7 Robolectric tests, each with a single `compose.setContent`. |

## 2. How to reproduce

```
# unit tests of the library module (JVM)
gradle :library:test --tests '*X4*'          # or the whole p2a-app workflow
python3 -I tools/l10n/check-strings.py
sh engine/tests/check_test_ids.sh
# bridge test C72 on Linux
engine/tests/run_tests.sh <bridge build> <darktable prefix> <darktable-tests> <out> C72
# CI
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/engine.yml/dispatches -f ref=x4-tag-dictionary
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/g0-app.yml/dispatches -f ref=x4-tag-dictionary -f 'inputs[tests]=C72'
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=x4-tag-dictionary
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=x4-tag-dictionary
```

## 3. Results

- C72 on the build workspace (x86_64, 2 cores): passed. Log: `docs/experiments/X4-results/c72-local.log`. It ran twice on the same configdir, because `data.db` persists between runs. The exported JPEG's `dc:subject` was checked for each combination of flags:
  - tags + synonyms: `public`, `aliasone`, `aliastwo`, `inner`. No `secret` (private), no `x4cat` (category).
  - tags only: no synonyms, no private tag.
  - tags + private: `secret` is exported.
  - after an empty set: every tag is exported as a keyword.
- CI on 81b029c, after the rebase onto main 83b560c (x3 had not landed yet):
  - engine.yml 49073478284: success for x86_64 and arm64-v8a. The rebase did not touch the engine.
  - g0-app 49076183162 with tests=C72: **PASS C72** on cr2, raf and arw (linux job). The apk job succeeded too.
  - p2a-app 49076184799: BUILD SUCCESSFUL. `X4TagDictionaryScreenshotTest`: 7 tests, 0 failed. No test failed in any module.
  - apk-only 49076186442: BUILD SUCCESSFUL.
  - An earlier p2a-app run, 49074047812, failed only in its final Publish step (GitHub API rate limit). All its tests passed.
- `:library:test`, which includes `X4TagDictionaryTest`, runs only in p2b-real-engine and was not dispatched. It was run on the build workspace instead: 12 tests, 0 failures. The whole library module passed: 10 suites, 0 failures.
- Not measured: how long a rename takes on a large library. It is one `dtb_metadata_set` per affected photo, plus one folder rescan per folder.

## 4. Upstream surprises

- `src/common/tags.c` `dt_tag_import`: a blank line creates the empty tag name, which `dt_tag_new` refuses. The code then carries on with `tagid = 1`, so synonyms that follow attach to tag id 1 and the import count goes up by one. The app skips blank lines instead.
- `dt_tag_import`: a `[category]` line sets the flags to exactly `DT_TF_CATEGORY`, which clears the private flag of an existing tag. The app does the same (see the test).
- `dt_tag_get_list_export`: in the loop under "reset private if export private", the loop variable `tagt` is unused; it reads `sorted_tags->data` each time. This only affects private tags. With the "private tags" flag on, a private tag is still exported, because `export_private_tags` short-circuits the check.
- `dt_tag_set_synonyms` edits its argument in place, through `dt_cleanup_synonyms`, so the bridge passes it a copy.

## 5. Open questions for the reviewer

1. Should tap stay a toggle (one tap attaches, a second detaches), or follow desktop's select / double-tap?
2. "darktable tags" reads the sidecars when it is switched on, and caches by XMP modification time; the index does not store darktable's own tags. Is that acceptable, or should the index gain a column for them?
3. Rename and delete leave photos with a guarded sidecar (from a newer darktable) unchanged, and report how many. Is that the wanted behaviour?
