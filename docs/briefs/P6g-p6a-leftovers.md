# Brief P6g: leftovers of P6a and follow-ups of P6f

Branch `p6g-p6a-leftovers` from `main` (this brief is its first commit). Read CLAUDE.md, PLAN.md 6.1 item 4, `docs/briefs/P6a-small-module-gaps.md` and its report (sections 1.1, 1.2, 2.2, 2.3 and the "differences from desktop"), and `docs/experiments/P6f-graph-editors-REPORT.md` (the open questions at the end). Read the manual page of each module before building. Desktop reference: the pinned submodule (`git submodule update --init --depth 1 upstream`). Medium package; work in the order below and commit per item. If an item turns out much larger than described, stop on that item, write down why with numbers, and go on to the next.

## 1. Engine-side "auto" and analyze actions (P6a 2.3)
Same method as P6a: the engine action calls desktop's own computation; where desktop's code is GUI-bound, a verbatim block in `engine/src/p6a_*.c` style (new file `p6g_actions.c`), guarded by a test that compares with desktop's callback compiled from source (extend C43 or a new id).
1. **levels "auto"** (`levels.c`): from the histogram desktop's pipe collects for the module.
2. **basic adjustments "auto" and its area picker** (`basicadj.c`): auto exposure from the module's input histogram, whole image and area.
3. **colour harmonizer "analyze"** (hue histogram collected in `process()`) and **"import"** (reads a palette — check what desktop reads and from where; if it needs a file the phone does not have, build analyze only and say so).
4. **color balance** (`colorbalance.c`, not color balance rgb): "optimize luma" and "neutralize colors" — desktop remembers picked patches in its panel; keep those patches in the app's module panel state (not in params, as desktop), one history item per finished pick.
5. **spektrafilm's two pickers**: desktop solves the film simulation for the picked value. Check first whether that solver can be called from the engine's compiled module (it is in upstream, already built into the APK) rather than copied. If it can be called: build it. If it would need a copy of the simulation: report the size and stop on this item (the reviewer decides).

Bridge: new actions in `dtbridge.h` + `docs/design/engine-api.md` 5.4, bridge tests at the next free C ids in `engine/tests/TEST-IDS.md`. Never touch `upstream/`.

## 2. Graduated density on-photo line (P6a 1.2)
Draw and drag the filter line on the photo (rotation and offset), as desktop's `graduatednd.c` mouse handlers do. Reuse the existing on-photo machinery (crop / perspective overlays or the gradient mask shape's line), do not write a new overlay system. One history item per finished drag; the sliders follow.

## 3. Follow-ups of P6f
1. rgb curve zoom: a reset gesture (double tap on the graph's empty area, or whatever tone curve already uses — be consistent).
2. The stand-in engine's `default_pos` reading for denoise (profiled) (report, section 4): fix so the stand-in starts in desktop's default mode.
3. raw denoise: "raw denoising only works for raw images" shown above the graph for raws — show it only when desktop does (non-raw input).

## 4. Tests
- Bridge (g0 with `tests=` limited to the new ids plus C14 and C43): each action against desktop's callback on cr2, raf, arw (0 difference, or the difference explained); XMP round trip; darktable-cli parity for the written params.
- JVM: color balance patch state, graduated line gesture → params maths.
- Screenshots (p2a): graduated density line in the three skins; harmonizer after analyze.
- Emulator (p2b): one tap test for levels auto and one for the graduated line drag (one history item, preview changes). Wait on real conditions. Run p2b at least twice on the final commit; both green.
- Update the audit counts (`tools/module-audit.py`) and remove the matching "not available" notes in `schema/overrides/*.json`; regenerate the unbound-controls list.

## 5. Out of scope
Saturation curve's histogram, liquify, colour checker, negadoctor, wavelet decompose (PLAN 6.1 item 5).

## Economy and report
One agent, no sub-agents; save tokens (no long log dumps into context, grep the artefacts). Report in `docs/experiments/P6g-p6a-leftovers-REPORT.md` as CLAUDE.md says, with CI run ids, and open the pull request with the REST API (`gh api repos/nannolo45/darktable-android/pulls -f title=... -f head=p6g-p6a-leftovers -f base=main -f body=...`; GraphQL is blocked). Do not merge it.
