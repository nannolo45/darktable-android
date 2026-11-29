# Brief P6i: liquify, and two P6h follow-ups

Branch `p6i-liquify` from `main` (this brief is its first commit). Last part of PLAN 6.1 item 5 (owner asked for item 5 on 29 Nov 2026). Read CLAUDE.md, PLAN.md 6.1, the liquify row of `docs/experiments/P5a-module-audit.md`, `docs/experiments/P6h-item5-small-REPORT.md` (open questions), and the manual page for liquify. Desktop reference: the pinned submodule (`git submodule update --init --depth 1 upstream`), `src/iop/liquify.c`. Large package; work in the order below and commit per step. If a step turns out much larger than described, stop on it, write down why with numbers, and go on.

## 1. Liquify engine side
Liquify's shapes live in its params (`dt_iop_liquify_params_t`: nodes of type point / line / curve, each with position, control points, radius, strength vector and warp type: linear / grow / shrink, plus feathering). Check first which of desktop's helpers (node add, path build, hit test, `_get_map_extent`, distortion functions) are reachable from the compiled module and which are GUI-bound. Bridge actions in `dtbridge.h` + `docs/design/engine-api.md` 5.4: list nodes, add point / line / curve, move a node or a handle (centre, radius, strength, control points), change warp type, delete node, toggle a segment line/curve, all writing params through the module's own code where possible (verbatim block in `engine/src/p6i_liquify.c` only where GUI-bound, guarded by a test comparing with desktop's code compiled from source, as P6a–P6h). One history item per finished gesture. Coordinates go through the existing `coords.c` (full image ↔ preview), as masks and retouch do.

## 2. Liquify on the photo
Reuse the on-photo machinery of masks (P3d) and retouch (P3m): overlay drawing, hit testing, drag, pinch. Desktop's tools: point, line, curve, node edit. Handles as desktop draws them (centre, radius circle, strength arrow, control points for curves). Panel: the tool buttons, warps count and nodes count as desktop shows them. Phone gestures: tap a tool then tap/drag on the photo to place; drag handles to edit; long press a node to delete (or desktop's equivalent through a menu); pinch on a selected node changes the radius. Write any difference from desktop in the report.

## 3. P6h follow-ups (owner's defaults)
1. Colour checker: the chart frame shows as soon as its collapsible section is open, as on desktop (remove the extra switch).
2. Mask shape rotation is written when the fingers lift, as retouch, not with "done".

## 4. Tests
- Bridge (g0 with `tests=` limited to new ids plus C14, C43, C50): add/move/delete nodes vs desktop's code; render with liquify nodes vs darktable-cli on the same XMP (cr2, raf, arw; 0 difference or explained); XMP round trip of a desktop-written liquify history (write one with darktable-cli or a committed hand-written XMP).
- JVM: gesture → params maths (handle drags, pinch radius).
- Screenshots (p2a): liquify with a point, a line and a curve in the three skins.
- Emulator (p2b): tap tests for placing a point, dragging its strength handle (one history item, preview changes), and deleting it. Wait on real conditions. Run p2b at least twice on the final commit; both green.
- Update audit counts (`tools/module-audit.py`), `schema/overrides/*.json` notes, unbound-controls list, PLAN 6.1 (item 5 done; mark what is left).

## 5. Out of scope
Retouch display modes (owner: no patch), keeping chart settings across restarts (owner: no), tablet.

## Economy and report
One agent, no sub-agents; save tokens (no long log dumps into context, grep the artefacts). Report in `docs/experiments/P6i-liquify-REPORT.md` as CLAUDE.md says, with CI run ids, and open the pull request with the REST API (`gh api repos/nannolo45/darktable-android/pulls -f title=... -f head=p6i-liquify -f base=main -f body=...`; GraphQL is blocked). Do not merge it.
