# P6i: liquify, and two P6h follow-ups (pull request description)

Branch `p6i-liquify` from main 88d70dd. Brief: `docs/briefs/P6i-liquify.md`. Last code commit **d55291e** (later
commits change this report only).

Measurements: **workspace** = build workspace, x86_64, 2 cores (the Linux build of the pinned darktable and the bridge
from P6h, rebuilt there); **CI** = GitHub runners, x86_64; **emulator** = CI's x86_64 Android emulator. None is a phone.

## 1. Failures, limits and shortfalls (read first)

1. **C55 on the X-Trans raw was killed on the workspace** (out of memory: the cgroup killed `dtb_test` at 4.4 GB
   resident after the curve case). On CI (g0 46309046626) C55 passed on raf as on cr2 and arw. The test renders the
   full image many times and keeps three full-size buffers; I did not shrink it.
2. **Desktop writes no history item when a node is added to a line** (`button_released`, ctrl+click on a line segment:
   the branch inserts the node but leaves `handled` at 0, so neither `update_warp_count` nor `sync_pipe` runs; the node
   reaches history with the next item). The bridge's `add_node` writes one item in both cases. C56 checks desktop's
   parameters after that gesture (equal) and that desktop wrote 0 items there.
3. **Desktop keeps GUI state in the parameters.** `mouse_moved` writes `header.hovered` and a click writes
   `header.selected` into `self->params`, so desktop's history items carry hover and selection flags. The bridge never
   sets them; C56 compares everything else (types, links, indices, every point, control1/2, warp type, status).
4. **Differences from desktop on the phone** (brief item 2):
   - no hover; handles are found within half a touch target on the screen (desktop: 25 pixels of the image, unscaled by
     zoom, `_hit_paths`), and the strength handle is taken at its tip (desktop: 5 pixels in from it);
   - line and curve tools: a tap per node and **"finish"** in the panel (desktop: right click); "cancel" drops them;
   - the node tool's long press on a centre deletes the node (desktop: right click); deleting a whole path, the warp
     type, the node type, line/curve and "add node" are **panel buttons for the selected node** (desktop: right click on
     the path, ctrl+click, ctrl+alt+click); "add node" places it at the segment's middle (desktop: where clicked);
   - desktop's scroll (size, shift: strength, ctrl: direction) works on the node being created; the phone has a
     **two-finger pinch on the selected node** for its radius instead (one item on the lift);
   - the stamp for new nodes starts at 0.09 of the picture's shorter side, strength 1.5 times that at angle 0, and
     keeps the last dragged radius and strength like desktop's preferences (desktop's first value comes from its
     preference sanitiser and the window size, `get_stamp_params`);
   - tools stay as desktop's: no tool on, no overlay; after a point the node tool is on; "draw multiple" (ctrl+click on
     a tool) is not built.
5. **The stand-in engine** (JVM and screenshot tests) keeps nodes in its history items and puts autosmooth control
   points a third of the way along a segment; desktop's linear system runs only in the real engine (C55, C56).
6. **Commit order:** step 3 (7559970) was committed before step 2 so CI could compile it while step 2 was
   written. `engine/include/dtbridge.h` changed in a comment only (the liquify actions in the module action list), as
   the brief asked; no signature changed.
7. **The colour checker frame follows the section's composition**: it shows while the rows of "calibrate with a color
   checker" are composed; if the module list scrolls the expanded panel out of the composition, the frame goes and
   comes back with it.
8. Changes outside `app/`, `schema/`, `engine/`: `tools/p6i-liquify-xmp.py` (new), `tools/module-audit.py` (verdict),
   `tools/app/emulator-p2b.sh` (P6iTapTest), `.github/workflows/g0-app.yml` (cache key gains `dtb_test_p6i.c` and the
   XMP tool), docs. No change under `upstream/`; the LPL contract and the layout are unchanged. Symbols: like
   p6h_actions.c, `p6i_liquify.c` compiles iop/liquify.c into the bridge (hidden visibility, entry points weak).

## 2. Item by item

| # | Item | State |
|---|---|---|
| 1 | liquify engine side | **done**: `engine/src/p6i_liquify.c`; actions in engine-api.md 5.4 and the `dtbridge.h` action list |
| 2 | liquify on the photo | **done** (differences: 1.4): `Liquify.kt`, `ui/LiquifyPanel.kt`, `ui/Photo.kt`, four icons |
| 3.1 | colour checker frame with its section | **done**: the P6h switch removed; P6hTapTest t3 no longer taps it |
| 3.2 | mask turn written on lift | **done** for a shape being edited (one `maskUpdate`, one item); a shape still being drawn is not in the edit, its turn goes with "done" |
| 4 | tests, audit, notes, PLAN | **done**: C55, C56, C57; P6iTest (8), P6i screenshots (3 skins), P6iTapTest (3); audit liquify works; PLAN 6.1 item 5 done. Override notes: none mention liquify and none were needed (the unbound-controls list is unchanged, `--check` passes) |

### 2.1 Which desktop code is reachable (item 1's first question)

Reachable from the compiled module, called directly: `node_alloc`, `alloc_move_to` / `alloc_line_to` /
`alloc_curve_to` (they read `g->node_index` only: a zeroed interface struct is given), `node_get`, `node_prev`,
`node_next`, `node_insert_before`, `node_delete`, `path_delete`, `node_gc`, `smooth_paths_linsys` (desktop's
`sync_pipe(TRUE)` runs it before every history item), `mix_warps`, `cmix`, `casteljau`, `find_nearest_on_line_t`,
`find_nearest_on_curve_t`, `_distort_paths_locked` (desktop's overlay transform). GUI-bound, copied verbatim in marked
blocks: the drag in `mouse_moved` (reads `g->dragging`, the view through `get_point_scale`; the two `dt_conf_set_float`
lines left out), the line/curve creation, add-node, warp-type and node-type cycles and line/curve toggle of
`button_released` (they read the tool buttons and modifiers). `_get_map_extent` and the distortion functions are
process()'s and are not needed: the bridge renders through the module's own process(). `_hit_paths` is not used: the
app hit-tests on screen.

## 3. How to reproduce

```
tools/fetch-darktable.sh /tmp/dt && tools/build-engine-linux.sh --deps-only
DTA_WORK=/tmp/dta-work tools/build-engine-linux.sh /tmp/dt /tmp/dt-linux
tools/engine-test/fetch-paths.sh /tmp/dtt images/mire1.cr2 images/xtransIV.raf images/hlrecovery.arw \
  0001-exposure/exposure.xmp 0146-lens-metadata-xtransIV-modversion-7/lens-metadata-xtransIV-modversion-7.xmp \
  0179-spektrafilm/spektrafilm.xmp
engine/tests/run_tests.sh /tmp/dt-linux/bridge-build /tmp/dt-linux /tmp/dtt /tmp/res C55 C56 C57
python3 -I tools/p6i-liquify-xmp.py write <test xmp> /tmp/hand.xmp     # (run_tests.sh does this itself, C57)
python3 -I tools/module-audit.py upstream/darktable --report docs/experiments/P5a-module-audit.md
python3 -I tools/schema-unbound-controls.py "scene-referred (sigmoid)" "modules: all" --check docs/experiments/P2j-results/unbound-controls-modules-all.txt
gh workflow run g0-app.yml --ref p6i-liquify -f tests="C14 C43 C50 C55 C56 C57"
gh workflow run p2a-app.yml --ref p6i-liquify
gh workflow run p2b-real-engine.yml --ref p6i-liquify
```
Logs: branch `ci-logs`, `runs/<id>-a1/` (g0: `g0-linux/<image>/C55.log`, `C56.log`, `C57.log`; p2b:
`p2b-emulator/p2b-test/p6i-results.txt`; p2a: `p2a-app/screenshots/*p6i*`).

## 4. Results

| Workflow | Run | Result |
|---|---|---|
| g0-app `tests=C14 C43 C50 C55 C56 C57` | 46309046626 (9b0973e, the engine; later commits do not touch `engine/`) | **success**: bridge suite 64 PASS, 0 FAIL on cr2, raf, arw; 24 darktable-cli comparisons of C55 and C57 all max 0; Android engines, APK, emulator job green |
| p2a-app | 46310563343 (a315abd) | **success**: tests_exit 0; P6iTest 8 tests, 0 failed; P6i screenshots in 3 skins; screen rules; unbound-controls list as committed |
| p2a-app | 46309194425 (7559970, step 3 alone) | success |
| p2b-real-engine | 46312009475 (d55291e) | **success**: 149 tests, 0 failed. P6iTapTest t1 "draw points" tapped, a press at (0.5, 0.5) dragged to (0.6, 0.45): history 11 -> 12, centre (0.5, 0.5), strength (0.600, 0.450), label "1 \| 1", preview changed; t2 the strength handle dragged from (0.53, 0.5) to (0.45, 0.65): history 12 -> 13, read back, preview changed; t3 long press on the centre: history 12 -> 13, label "0 \| 0"; P6hTapTest t3 (no switch now) passed |
| p2b-real-engine | 46315646419 (d55291e) | **success**: 149 tests, 0 failed; the same P6i numbers |

**C55** (through the API; cr2 / raf / arw on CI, the numbers below are cr2 on the workspace): every writing action
one history item (`add_point` 9 -> 10 ... `delete path` 26 -> 27); a point at (0.5, 0.5) with radius 390.8 px and
strength 278.5 px reads back within 1e-3 and changes the render (max 255 on cr2, 201 on arw); one undo removes it and
switches the module off; the line's nodes share the first node's radius and strength vector; the curve's autosmooth
control points are solved (node 5: ctrl1 0.6517 0.6583, ctrl2 0.6833 0.6167), label "3 | 7"; strength, centre,
radius, both feathering handles (0.4 as dragged, clamped at 1), warp type cycle and set, node type cycle, a cusp
node's ctrl2 (kept where dragged), line <-> curve, add node on a line and on a curve, delete node, delete path; a
moved strength handle changes the render (max 255 cr2, 204 arw) and one undo restores it exactly (max 0); refusals
(malformed point, unknown space, kind, handle, node, warp type of a line node, node type of a line node, segment on a
first node, 101st node) write nothing; "image" -> "processed" spaces agree to 0; the nodes after the XMP round trip
are identical; the 100-node limit holds (98 + 3 refused, + 2 accepted). darktable-cli parity on six XMPs per image:
max 0.

**C56** (desktop's own `button_pressed` / `mouse_moved` / `button_released` and `_btn_make_radio_cb`, compiled from
liquify.c with a stand-in view, driven through 14 gestures against the bridge's actions): point (tool, press, drag,
release), line and curve (three clicks, right click), drags of strength, a line centre, a curve centre, radius and a
cusp node's ctrl2, ctrl+click on the strength handle and on a curve node, ctrl+alt+click on a line, ctrl+click on a
curve and on a line, right click on a node and on a path. Desktop wrote one history item for each (none for the node
added to a line, 1.2); worst point difference 7.3e-4 px (cr2, arw), 4.9e-4 px (raf) in full-image pixels, from
desktop adding the pointer's moves one by one where the bridge sets the end point; no structural difference.

**C57** (tools/p6i-liquify-xmp.py appends one liquify item, packed from liquify.c's structures, to each test edit):
the nodes read as written ("3 | 7", the point at (600, 500) with radius 150, radial grow, the curve's links);
the bridge's XMP keeps the 7600 parameter bytes identical; darktable-cli on the hand-written file and on the
bridge's file both equal the bridge's render (max 0).

Audit: liquify missing -> works. All modules: works 64 -> 65, partly 16; current modules: works 58, partly 12,
missing 4.

## 5. Surprises in upstream

- `liquify.c button_released`: adding a node to a line (ctrl+click) sets no `handled`, so no history item (1.2).
- `liquify.c mouse_moved` / `button_released` write `header.hovered` and `header.selected` into the parameters (1.3).
- `liquify.c get_stamp_params`: `dt_conf_get_sanitize_float` does not clamp its blended value, so a first strength of
  0 becomes 0.375 times the radius, below its own lower limit of 0.5; it converges over later calls (read in the code, not measured).
- `liquify.c _hit_paths`: the 25-pixel hit distance is compared with distances in image pixels (not scaled by zoom).
- `liquify.c` defines `dt_liquify_layers` and `dt_liquify_ui_widths` as non-static globals and `mouse_moved` etc. as
  plain functions: a second copy in one program (the test driver also compiles channelmixerrgb.c) needs renaming;
  `pickref_liquify_p6i.c` renames the entry points with macros.

## 6. Open questions for the reviewer

1. "add node" on the phone places the node at the segment's middle; worth a tap-on-the-path mode (desktop's
   ctrl+click where clicked)?
2. Desktop's "draw multiple" (ctrl+click on a tool keeps it on after each shape): wanted as a long press on the tool
   button, as retouch's?
3. The hover and selection flags desktop stores in the parameters: the bridge leaves them 0. Fine, or should
   `select` write `selected` as desktop does (it changes the XMP's bytes, not the render)?

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKp8VmDiTZaMS4bkHS9
