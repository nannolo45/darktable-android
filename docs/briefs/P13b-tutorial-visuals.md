# P13b: the tutorial made clear (pictures, animations) and module groups on either side

Owner, 13 Dec 2026, after trying the setup on the phone (sumi theme): "Basically everything in that screen [touch
and gestures] isn't super clear. And in general have a look again at the tutorial and add more
screenshots/animations/visual cues on what things do. You can have the setup go a bit longer if needed, the main
thing is it has to be clear. Also for the module groups, one should be able to place them on either side."

Follows brief `P13a-first-run-tutorial.md` (read it first; its section 0 lists the code). Two work packages, each one
branch and one pull request:

- **P13b-1 `p13b-1-groups-side`**: module groups on the left or the right.
- **P13b-2 `p13b-2-visuals`**: pictures and animations through the setup and the tours.

The rule for every text and picture here: **a person who has never used darktable must understand, from the page
alone, what each choice does and what will happen in the app.** No jargon without a picture or a plain sentence
beside it; no list that does not say whether it is a choice or information.

## P13b-1: module groups on either side

Today: darktable and sumi themes: `L1Prefs.groupsPlacement` = TABS (above the list) or STRIP (a narrow strip beside
the list); modern and soft themes: `L1ModulesView.RAIL` puts the groups in a rail beside the modules; simplified mode
(`SimpleWorkspace`, `strip = …`) follows the same choice. Find which side the strip and the rail are on now
(`PhoneWorkspace` in `ui/ModuleList.kt`, `ui/l1/L1Modules.kt`, `ui/SimplePanel.kt`, the tablet layout too).

1. New setting `L1Prefs.groupsSide`: `LEFT` / `RIGHT` (stored key `groups_side`; default = the side they are on
   today, so nobody's screen changes). It applies wherever the groups are beside the list: the strip (darktable,
   sumi), the rail (modern, soft, and their grid/list if those show a groups rail), simplified mode's group strip, on
   phone and tablet. It does nothing for tabs above the list.
2. Settings › look › module layout: a row "module groups side" (left / right), shown when the groups are beside the
   list (strip chosen, or modern/soft with the rail); with an entry in `settingsIndex()`.
3. Setup, darkroom layout step: when "a strip beside the list" (or "rail") is the chosen option, a second choice
   "on the left / on the right" appears under it, each with its drawing (the existing `LayoutDiagram`, mirrored).
4. The darkroom tour's groups stop highlights the strip where it is (the anchor moves with it; the card placement test
   must pass on both sides).
5. Tests: unit (stored value, default, old files without the key); screenshot of the darkroom with the strip right
   and left in darktable and modern, simplified strip right; setup layout step with the side choice; tour groups stop
   with the strip on the right; Italian cut-off on the new rows.

## P13b-2: pictures and animations

### Owner, 13 Dec 2026 (after seeing the first drawings): "still too abstract. Can you fit a screenshot or simplified view of what's actually going to be displayed?"
**Hard rule for every picture in the setup and the tours: it is the real app, drawn small.** Not coloured blocks.
Render the actual composables (`LighttableScreen` with the interface preview's sample series and thumbnails, the
darkroom on the stand-in engine as the screenshot tests already do, the real side panels, the real quick sheet, the
real bottom bar), at phone proportions, scaled down into a frame (a phone outline), in the theme and variant chosen
at that moment, with touch disabled inside. The finger mark and the result (selection, sheet, panel, full screen)
happen on that real miniature. If a real screen cannot be drawn small without crashing or costing too much (measure
on the stand-in engine; no engine renders inside the setup), use a static screenshot of that same screen made by a
screenshot test and packed as a resource, refreshed by the test (say which ones in the PR). The abstract
`LayoutDiagram` blocks are removed everywhere, including the darkroom layout step and the groups side choice.
Text labels ("photo", "module groups", "modules") point at the real parts of the miniature.

### The building block: `SetupPicture`
A real miniature of the app (see the hard rule above) in a phone outline, in `app/darkroom/.../ui/SetupPictures.kt`. On top of it a **finger mark** (a circle)
that can tap, double tap, hold, drag and swipe, and the screen answers (a tile becomes selected, a panel slides in, a
sheet rises, the photo changes).

- Animations loop quietly (about 2 to 3 s a loop, a short rest between loops), one `rememberInfiniteTransition` per
  picture, nothing animates off screen.
- Motion can be switched off: `LocalTutorialMotion` (CompositionLocal, default on). The host turns it off when the
  system's animator duration scale is 0 ("remove animations"); then each picture shows its **result frame** with the
  finger mark at rest and an arrow for the direction. Screenshot tests run with motion off (deterministic) and one
  test per picture kind checks two fixed progress values through a `progress` parameter.
- Every picture has a caption (one line) under it; the picture never carries the meaning alone.
- Sizes: wide enough to read on a 360 dp phone (about a third of the width for an option's picture; a step's main
  picture may be larger, centred). They follow the theme and variant like everything else (add them to
  `P13aThemesScreenshotTest`).

### Setup, step by step (the setup may get longer; split steps rather than crowd them)
1. **Welcome**: a picture pair with captions: the lighttable ("all your photos") → double tap → the darkroom ("edit
   one photo"), animated finger double-tapping a tile. Language choice stays.
2. **Theme**: under the theme cards a **live mini darkroom and mini lighttable in the chosen theme and variant** (the
   real tokens: `DtTokens.load(skin, variant)` in a nested `DtTheme`), so the person sees the look and the two layouts
   (panels vs bottom-tab phone darkroom) before choosing. Tapping a card updates it at once.
3. **Darkroom layout**: one large picture at the top, "your darkroom", that redraws with every choice on the page
   (groups as tabs / strip left / strip right; list / grid / rail; modules / simplified sliders), with three labelled
   parts: "photo", "module groups", "modules" (labels as text beside the picture with leader marks, not inside tiny
   boxes). The options below keep small pictures. "module groups" gets one plain sentence saying what a group is
   ("modules sorted by what they do: base, colour, correct, effect").
4. **Photos**: picture: a folder on the phone → photos appear in the lighttable; a second small picture for "all files
   access" (the app reads the folder in place vs copies photos in). The two switches each get a one-line example
   ("Holiday/ and Holiday/day 1/ are both read"; "IMG_1.RAF yes, IMG_1.JPG no").
5. **Storage**: picture of a folder listing: `IMG_0001.RAF` and, appearing beside it, `IMG_0001.RAF.xmp` ("your edit,
   a small text file; the photo itself is never changed"); the export row with an arrow to the chosen folder; the
   cache row with a sentence on what the cache is for.
6. **Tone mapper**: keep the list; add a "recommended" mark on sigmoid and one sentence at the top in plain words
   ("a raw photo looks flat until a tone mapper gives it contrast; this picks which one new photos start with").
   **No invented before/after photos and no made-up curves**: a picture here must be true, and true pictures need
   rendered samples, which is not part of this brief (list it as an open question with what it would take).
7. **Touch: holding a photo** (first half of today's gestures step): the four choices, each with an **animated**
   mini lighttable: finger holds a tile → (select several: tile selected, finger drags, more selected) / (rate and
   label: sheet rises with stars) / (open the actions: side panel slides in) / (full screen: the photo grows).
8. **Touch: panels and swipes** (second half): first an animated picture of opening a side panel with the swipe that
   is set now, then the three ways to close it, each animated (opposite swipe / same swipe again / either). Then
   "swipes that already work": not a text list but a **grid of small animated cards**, one per action from
   `gestureSummary`, each showing the gesture on a mini lighttable or darkroom (one finger or two, direction, where:
   over the photos, on the top bar, on the bottom bar) with the action as its caption; an action with several
   gestures shows the first and says "also: …" in words. A closing sentence: "settings › touch & gestures changes
   each of these" (a sentence, not a link out of the setup).
9. **Extras**: each row gets its one plain sentence (file format: "JPEG for sharing, TIFF for further editing";
   size; colour space as merged; AI; GPU). No pictures needed.
10. **Ready**: unchanged, plus the "your darkroom" picture from step 3 next to the summary.

"step n of N" follows the new count. Update `SetupStep`, the tests that list the steps, and
`P13a-first-run-tutorial.md` (a short "superseded by P13b" note at its section 2).

### The tours
- A stop that is about a gesture shows the gesture **on the real screen**: the finger mark animates over the
  highlighted element (tap, double tap, hold, swipe in the direction that is set, drag for the split handle and for
  reordering modules). `TourStop` gets an optional `cue: TourCue?` (kind + direction, built from the same settings as
  the sentence); `tourStops` stays pure and tested.
- The highlight outline pulses gently (motion on) so the eye finds it.
- With motion off: a static finger mark with a direction arrow.
- The card keeps its text; cue and text must never disagree (one test: for every stop with a cue, the cue's gesture is
  the one its sentence names, for default and for changed gestures).

### Tests for P13b-2
- Every setup step in darktable-dark and modern-dark plus sumi-dark (the owner's theme), motion off; the Italian
  360 dp flow with the cut-off check on every step; the themes × variants test extended to the two touch steps.
- For each picture kind: two fixed progress frames (start, result) as screenshots, and a test that motion off shows
  the result frame.
- Tours: a cue screenshot for tap, double tap, hold, swipe (both layouts), drag; card and cue do not cover the
  highlighted element's centre; existing tour tests stay green; without a tour, existing screenshots stay
  pixel-identical.
- `check-strings.py`, `check-screen-rules.py`.

## Rules (as P13a section 4)
CLAUDE.md applies. No bridge or upstream change. CI only: push, dispatch `p2a-app` and (when `app/app-engine`
changes) `apk-only`, a few minutes apart; judge by the job log. Look at your own screenshots before saying done: a
picture that cannot be understood at phone size is not done. Report plainly what is partly done.

## Added by the owner, 13 Dec 2026 (same evening)

### Cross-check: has the setup every base setting? (P13b-2)
The first plan missed the export colour space; the owner noticed. So, as part of P13b-2: go through
`docs/inventory/preferences-mapping.md` (every row decided **a** or **b**) and the export screen's settings
(`ExportSettings`), and put a table in the pull request: setting, "in the setup (step n)" or "left to settings" with
the reason in a few words. A setting belongs in the setup when a new user would otherwise get a result they did not
expect on day one (where files go, what is written next to their photos, how exported pictures look, what a touch
does); a tuning knob with a safe default does not. Already decided to add: export colour space (merged), **JPEG
quality** beside the file format, and **"create XMP files: after edit / on import"** on the storage step beside
"write the XMP next to the photo". Anything else the table turns up: add it if it meets the test above, and say so.

### P13b-3 `p13b-3-tone-samples`: real before/after pictures for the tone mapper step
Owner: "Sure lets do real photos. Try and find stock raw photos to process and beware of copyright issues. See if
darktable already provides something similar."

What was checked already (reviewer, 13 Dec): darktable ships no sample photos. Its integration test set
(`darktable-org/darktable-tests`, `images/`: mire1.cr2, mire1-xtrans.raf, hlrecovery.arw, bayer4.crw, xtransIV.raf)
has **no licence statement for the images**, so they are not to be bundled. raw.pixls.us is the source to use: its
files are dedicated to the public domain under **CC0** where tagged so ("can safely be redistributed without
attribution", pixls.us announcement of Jan 2017); not every file there is CC0, so the tag is checked per file.

1. **Pick the photo(s)**: from raw.pixls.us only, and only entries whose own record says CC0 (the site's listing
   carries the licence per file; record what you read and where). The cloud container cannot reach raw.pixls.us; a
   GitHub runner can. Add a workflow_dispatch workflow (or a job of an existing one) that downloads a list of
   candidate entries, checks each one's licence field, and renders each through the Linux engine build
   (`engine/tests/build-darktable-linux.sh`, as `g0-app`'s linux job and `p10f-linux-engine` do) with the default
   sigmoid workflow at about 1000 px, publishing the results as release files so the reviewer can look. Aim for 8 to
   12 candidates of ordinary outdoor scenes with bright sky and dark shadows (that is where tone mappers differ);
   people's faces, number plates, brand logos and artworks are out, whatever the licence.
2. The reviewer picks one or two. Then render **each `PixelWorkflow` value** for the pick(s) through the bridge
   (new photo, no edit, that workflow's auto-applied defaults, nothing else), export sRGB JPEG, long edge about 720 px,
   quality about 85 (keep each under ~120 KB). "none" is rendered too: that flat picture is the "before".
3. Commit the rendered JPEGs (not the raw) under `app/darkroom/src/main/res/drawable-nodpi/` (or assets), plus
   `docs/credits/tone-samples.md`: for each source file its raw.pixls.us page, direct URL, SHA-256, camera, the
   licence as stated there, the date read, and the exact commands/workflow that made the renders (so they can be
   made again when the engine changes). Add the credit to settings › about (one line: "sample photos: raw.pixls.us,
   CC0") even though CC0 does not require it.
4. Setup, tone mapper step: each choice shows its real render as a thumbnail; the chosen one is shown large at the
   top beside the "none" render with a caption ("without a tone mapper" / "with sigmoid"); tap a thumbnail to
   choose. Caption under the large pair: "the same photo, untouched, as each choice starts it".
5. Tests: screenshot of the step in darktable, modern and sumi; Italian cut-off; a unit test that every
   `PixelWorkflow` value has its picture. The pictures are the same in every theme (they are photos, not drawings).
If no suitable CC0 file can be confirmed, stop and report; do not fall back to a file with an unclear licence.
