#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Bridge tests on three test images: T1 to T9 and X1 (brief S3), C1 to C7
# (brief P1a, Engine API v1 section 4), C8, C9 (brief P1c), C10 to C16
# (brief P1b part 1, engine-api.md section 5), C17 and later (P1b part 2,
# section 6), C25 (brief P3c: the picker actions against darktable's own
# callbacks, tests/dtb_pickref).
#
#   engine/tests/run_tests.sh <bridge build dir> <darktable prefix> <darktable-tests dir> <output dir> [T1 C2 ...]
#
# Pixel comparisons are made against darktable-cli of the same darktable
# build. Writes <output dir>/summary.txt and one log per test and image.
# Exit status: 0 if every test passed.
set -u

BRIDGE_BUILD=$(cd "${1:?bridge build dir}" && pwd)
DT_PREFIX=$(cd "${2:?darktable prefix}" && pwd)
TESTS=$(cd "${3:?darktable-tests dir}" && pwd)
OUT=${4:?output dir}
shift 4
ONLY="$*"
HERE=$(cd "$(dirname "$0")" && pwd)
export DT_PREFIX
# brief P5c: every test id must be in TEST-IDS.md and used once; new ids are taken from there
sh "$HERE/check_test_ids.sh" || exit 1

DTB="$BRIDGE_BUILD/tests/dtb_test"
# DTB_TEST_RESOURCELEVEL (for example "small"): darktable's memory budget, for
# the bridge and darktable-cli alike, on a machine shared with other work.
# Unset = darktable's default (as in CI).
CLI_LEVEL=""
[ -n "${DTB_TEST_RESOURCELEVEL:-}" ] && CLI_LEVEL="--conf resourcelevel=$DTB_TEST_RESOURCELEVEL"
[ -n "${DTB_TEST_RESOURCELEVEL:-}" ] && export DTB_TEST_RESOURCELEVEL
CLI="$DT_PREFIX/bin/darktable-cli"
# brief P4b: darktable is built with OpenCL now; every darktable-cli reference runs with --disable-opencl, so the
# references stay CPU renders even where an OpenCL device exists (PoCL on the runner for C36)
CMP="python3 -I $HERE/compare.py"
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
SUMMARY="$OUT/summary.txt"
: > "$SUMMARY"

# name | raw | xmp | image class
CASES="
cr2|images/mire1.cr2|0001-exposure/exposure.xmp|bayer
raf|images/xtransIV.raf|0146-lens-metadata-xtransIV-modversion-7/lens-metadata-xtransIV-modversion-7.xmp|xtrans
arw|images/hlrecovery.arw|0179-spektrafilm/spektrafilm.xmp|bayer
"

FAILED=0
note() { echo "$*" | tee -a "$SUMMARY"; }
pass() { note "PASS $1 $2: $3"; }
fail() { note "FAIL $1 $2: $3"; FAILED=1; }
want() { [ -z "$ONLY" ] || echo " $ONLY " | grep -q " $1 "; }

# darktable-cli export to PNG, with a configuration of its own
cli() { # raw xmp out.png log
  rm -f "$3"
  "$CLI" "$1" "$2" "$3" --core --disable-opencl --configdir "$OUT/cli-config" --cachedir "$OUT/cli-cache" $CLI_LEVEL \
    >> "$4" 2>&1
}

# compare and record: test case a b [extra compare args]
cmp_rec() {
  t=$1; c=$2; a=$3; b=$4; shift 4
  r=$($CMP "$a" "$b" "$@" 2>&1); s=$?
  echo "$t $c $(basename "$a") vs $(basename "$b") $*: $r" >> "$OUT/comparisons.txt"
  if [ $s -eq 0 ]; then pass "$t" "$c" "$r"; else fail "$t" "$c" "$r"; fi
}

result() { grep "^RESULT $2" "$1" | head -1 | cut -d' ' -f3-; }

md5_before=$(cd "$TESTS" && md5sum images/mire1.cr2 images/xtransIV.raf images/hlrecovery.arw)

echo "$CASES" | while IFS='|' read -r C RAW XMP CLASS; do
  [ -n "$C" ] || continue
  RAW="$TESTS/$RAW"; XMP="$TESTS/$XMP"
  D="$OUT/$C"; mkdir -p "$D"
  W="$D/work"
  note "== $C: $(basename "$RAW") with $(basename "$XMP")"

  cli "$RAW" "$XMP" "$D/cli.png" "$D/cli.log"

  if want T1; then
    rm -f "$D/bridge.ppm"
    "$DTB" "$W" render "$RAW" "$XMP" "$D/bridge.ppm" > "$D/T1.log" 2>&1 \
      || fail T1 "$C" "driver failed, see $D/T1.log"
    cmp_rec T1 "$C" "$D/bridge.ppm" "$D/cli.png"
    # the JSON the app will parse: modules and history must be valid JSON
    "$DTB" "$W" modules "$RAW" "$XMP" > "$D/modules.log" 2>&1
    if grep -E '^[[{]' "$D/modules.log" | python3 -I -c '
import json, sys
docs = [json.loads(l) for l in sys.stdin]
assert len(docs) == 2 and isinstance(docs[0], list) and "items" in docs[1] and "end" in docs[1]
print(len(docs[0]), "module instances,", len(docs[1]["items"]), "history items")' > "$D/json.txt" 2>&1
    then pass T1 "$C" "modules and history JSON parse: $(cat "$D/json.txt")"
    else fail T1 "$C" "invalid JSON from the bridge: $(tail -1 "$D/json.txt")"; fi
  fi

  if want T2; then
    if "$DTB" "$W" param "$RAW" "$XMP" "$D" > "$D/T2.log" 2>&1; then
      pass T2 "$C" "history $(result "$D/T2.log" history_before) -> $(result "$D/T2.log" history_after), exposure $(result "$D/T2.log" exposure_before) -> $(result "$D/T2.log" exposure_after)"
    else
      fail T2 "$C" "driver checks failed, see $D/T2.log"
    fi
    cli "$RAW" "$D/param.xmp" "$D/param_cli.png" "$D/cli.log"
    cmp_rec T2 "$C" "$D/param_bridge.ppm" "$D/param_cli.png"
  fi

  if want T3; then
    if "$DTB" "$W" instances "$RAW" "$XMP" "$D" > "$D/T3.log" 2>&1; then
      pass T3 "$C" "duplicate/change/off/on in session (new priority $(result "$D/T3.log" new_priority))"
    else
      fail T3 "$C" "driver checks failed, see $D/T3.log"
    fi
    # a fresh session reproduces the instances and the image
    "$DTB" "$W" exposures "$RAW" "$D/instances.xmp" > "$D/T3-reopen.log" 2>&1
    grep '^RESULT after exposure' "$D/T3.log" | sed 's/^RESULT after //' > "$D/T3-a.txt"
    grep '^RESULT listed exposure' "$D/T3-reopen.log" | sed 's/^RESULT listed //' > "$D/T3-b.txt"
    if [ -s "$D/T3-a.txt" ] && cmp -s "$D/T3-a.txt" "$D/T3-b.txt"; then
      pass T3 "$C" "fresh session lists the same exposure instances: $(tr '\n' ';' < "$D/T3-b.txt")"
    else
      fail T3 "$C" "instances differ after reopening: $(tr '\n' ';' < "$D/T3-a.txt") vs $(tr '\n' ';' < "$D/T3-b.txt")"
    fi
    "$DTB" "$W" render "$RAW" "$D/instances.xmp" "$D/instances_reopen.ppm" > "$D/T3-render.log" 2>&1
    cmp_rec T3 "$C" "$D/instances_reopen.ppm" "$D/instances_bridge.ppm" --tolerance 0
    cli "$RAW" "$D/instances.xmp" "$D/instances_cli.png" "$D/cli.log"
    cmp_rec T3 "$C" "$D/instances_bridge.ppm" "$D/instances_cli.png"
    # what darktable itself reads from the XMP: darktable-cli --verbose prints
    # the history it loaded into its library (the desktop's read path)
    "$CLI" "$RAW" "$D/instances.xmp" "$D/instances_cli_v.png" --verbose --core --disable-opencl $CLI_LEVEL \
      --configdir "$OUT/cli-config" --cachedir "$OUT/cli-cache" > "$D/T3-cli-history.txt" 2>&1
    rm -f "$D/instances_cli_v.png"
  fi

  if want T4; then
    if "$DTB" "$W" history "$RAW" "$XMP" "$D" > "$D/T4.log" 2>&1; then
      pass T4 "$C" "$(result "$D/T4.log" history); goto $(result "$D/T4.log" goto); back to top: $(result "$D/T4.log" goto_back_to_top); $(result "$D/T4.log" compressed); compress vs top: $(result "$D/T4.log" compress_vs_top)"
    else
      fail T4 "$C" "driver checks failed, see $D/T4.log"
    fi
    cli "$RAW" "$D/history_back.xmp" "$D/history_back_cli.png" "$D/cli.log"
    cmp_rec T4 "$C" "$D/history_back.ppm" "$D/history_back_cli.png"
    cli "$RAW" "$D/history_compressed.xmp" "$D/history_compressed_cli.png" "$D/cli.log"
    cmp_rec T4 "$C" "$D/history_compressed.ppm" "$D/history_compressed_cli.png"
  fi

  if want T5; then
    # render_region renders with an internal margin: the region must equal
    # the crop of the full render exactly (Engine API 2.7), and the crop of
    # darktable-cli's export. P1c: the only sanctioned exceptions are the
    # lines of t5_expected.txt (image, case, region, max, mean): a listed
    # difference passes within its bounds; anything not listed must be exact.
    t5_case() { # case log-dir [env...]
      tc=$1; td=$2; shift 2
      mkdir -p "$td"
      env "$@" "$DTB" "$W" region "$RAW" "$XMP" "$td" > "$td/T5.log" 2>&1 || fail T5 "$C" "$tc: driver failed, see $td/T5.log"
      for i in 0 1 2; do
        note "INFO T5 $C $tc region $i: $(grep "^RESULT region $i at" "$td/T5.log" | cut -d' ' -f3-)"
        bound=$(awk -v a="$C" -v b="$tc" -v r="$i" '$1 == a && $2 == b && $3 == r { print $4, $5 }' "$HERE/t5_expected.txt")
        if [ -n "$bound" ]; then
          set -- $bound
          cmp_rec T5 "$C/$tc/region$i" "$td/region$i.ppm" "$td/region${i}_crop.ppm" --tolerance "$1" --mean-tolerance "$2"
          note "INFO T5 $C $tc region $i is a listed difference (t5_expected.txt): bounds max $1, mean $2"
        else
          cmp_rec T5 "$C/$tc/region$i" "$td/region$i.ppm" "$td/region${i}_crop.ppm" --tolerance 0
        fi
        # regions in reverse order, after the others: the same pixels
        again=$(grep "^RESULT region $i again" "$td/T5.log" | sed 's/.*max \([0-9]*\) mean \([0-9.]*\).*/\1 \2/')
        set -- $again
        if [ -n "$bound" ]; then lim=$(echo "$bound" | cut -d' ' -f1); else lim=0; fi
        if [ -n "${1:-}" ] && [ "$1" -le "$lim" ]; then pass T5 "$C" "$tc region $i rendered again after the others: max $1 mean $2"
        else fail T5 "$C" "$tc region $i rendered again after the others: max ${1:-?} mean ${2:-?}"; fi
      done
      note "INFO T5 $C $tc at scale 0.5: $(grep '^RESULT half_scale' "$td/T5.log" | cut -d' ' -f3- | tr '\n' ';')"
    }
    t5_case base "$D"
    for i in 0 1 2; do
      set -- $(result "$D/T5.log" "region${i}_origin")
      bound=$(awk -v a="$C" -v r="$i" '$1 == a && $2 == "base" && $3 == r { print $4, $5 }' "$HERE/t5_expected.txt")
      if [ -n "$bound" ]; then
        b1=$(echo "$bound" | cut -d' ' -f1); b2=$(echo "$bound" | cut -d' ' -f2)
        cmp_rec T5 "$C/base/region$i-vs-cli" "$D/region$i.ppm" "$D/cli.png" --crop "$1" "$2" 512 512 --tolerance "$b1" --mean-tolerance "$b2"
      else
        cmp_rec T5 "$C/base/region$i-vs-cli" "$D/region$i.ppm" "$D/cli.png" --crop "$1" "$2" 512 512 --tolerance 0
      fi
    done
    # P1c: modules with a spatial reach, switched on with their defaults on
    # top of the test edit, on the 10 MP image (the bridge widens the margin
    # for the modules of render.c's _reach_modules)
    if [ "$C" = cr2 ]; then
      for op in shadhi lowpass soften bloom denoiseprofile monochrome bilat bilateral \
                sharpen diffuse filmicrgb atrous colorequal nlmeans defringe globaltonemap; do
        t5_case "on-$op" "$D/T5-$op" DTB_TEST_ON="$op"
      done
    fi
  fi

  if want T6 || want C6; then
    # the engine's own exposure version, read through the bridge
    ev=$("$DTB" "$W" modules "$RAW" "$XMP" 2>/dev/null | grep '^\[' | python3 -I -c '
import json, sys
print([m["version"] for m in json.loads(sys.stdin.readline()) if m["op"] == "exposure"][0])')
    python3 -I "$HERE/make_guard_xmps.py" "$XMP" "$D" exposure "$ev" > "$D/T6-make.log" 2>&1
  fi

  if want T6; then
    sum_before=$(md5sum "$D/newer.xmp" "$D/unknown.xmp" "$XMP" | cut -d' ' -f1 | tr '\n' ' ')
    if "$DTB" "$W" guard "$RAW" "$XMP" "$D" > "$D/T6.log" 2>&1; then
      pass T6 "$C" "$(tr '\n' ' ' < "$D/T6-make.log")reported and refused (see T6.log)"
    else
      fail T6 "$C" "driver checks failed, see $D/T6.log"
    fi
    sum_after=$(md5sum "$D/newer.xmp" "$D/unknown.xmp" "$XMP" | cut -d' ' -f1 | tr '\n' ' ')
    if [ "$sum_before" = "$sum_after" ]; then pass T6 "$C" "guarded files unchanged"
    else fail T6 "$C" "a guarded file changed"; fi
  fi

  if want T7; then
    if "$DTB" "$W" timing "$RAW" "$XMP" "$D" > "$D/T7.log" 2>&1; then
      note "INFO T7 $C ($(uname -m), $(nproc) cores): $(grep '^RESULT' "$D/T7.log" | grep -v 'engine\|exit' | cut -d' ' -f2- | tr '\n' ';')"
    else
      fail T7 "$C" "driver failed, see $D/T7.log"
    fi
  fi

  if want T8; then
    if "$DTB" "$W" cancel "$RAW" "$XMP" "$D" > "$D/T8.log" 2>&1; then
      pass T8 "$C" "worst latency $(result "$D/T8.log" cancel_worst_latency_s) s; after cancels: $(result "$D/T8.log" after_cancel_vs_reference)"
    else
      fail T8 "$C" "driver checks failed, see $D/T8.log"
    fi
  fi

  if want T9; then
    if "$DTB" "$W" mask "$RAW" "$XMP" "$D" > "$D/T9.log" 2>&1; then
      pass T9 "$C" "local: inside $(result "$D/T9.log" mask_change_inside_mean), corners $(result "$D/T9.log" mask_change_corners_mean)"
    else
      fail T9 "$C" "driver checks failed, see $D/T9.log"
    fi
    cli "$RAW" "$D/mask.xmp" "$D/mask_cli.png" "$D/cli.log"
    cmp_rec T9 "$C" "$D/mask_bridge.ppm" "$D/mask_cli.png"
  fi

  # X1, beyond T1 to T9: preview, JPEG export, instance move and delete
  if want X1; then
    if "$DTB" "$W" extras "$RAW" "$XMP" "$D" > "$D/X1.log" 2>&1; then
      pass X1 "$C" "move/new/duplicate/delete in session: $(grep '^RESULT after' "$D/X1.log" | cut -d' ' -f3- | tr '\n' ';')"
    else
      fail X1 "$C" "driver checks failed, see $D/X1.log"
    fi
    cli "$RAW" "$D/x_move.xmp" "$D/x_move_cli.png" "$D/cli.log"
    cmp_rec X1 "$C" "$D/x_move_bridge.ppm" "$D/x_move_cli.png"
    cli "$RAW" "$D/x_delete.xmp" "$D/x_delete_cli.png" "$D/cli.log"
    cmp_rec X1 "$C" "$D/x_delete_bridge.ppm" "$D/x_delete_cli.png"
    "$DTB" "$W" exposures "$RAW" "$D/x_delete.xmp" > "$D/X1-reopen.log" 2>&1
    grep '^RESULT after exposure' "$D/X1.log" | sed 's/^RESULT after //' > "$D/X1-a.txt"
    grep '^RESULT listed exposure' "$D/X1-reopen.log" | sed 's/^RESULT listed //' > "$D/X1-b.txt"
    if [ -s "$D/X1-a.txt" ] && cmp -s "$D/X1-a.txt" "$D/X1-b.txt"; then
      pass X1 "$C" "fresh session lists the same instances after delete"
    else
      fail X1 "$C" "instances differ after reopening: $(tr '\n' ';' < "$D/X1-a.txt") vs $(tr '\n' ';' < "$D/X1-b.txt")"
    fi
    # JPEG: the same encoder and quality, so the decoded pixels must match
    rm -f "$D/x_export_cli.jpg"
    "$CLI" "$RAW" "$XMP" "$D/x_export_cli.jpg" --core --disable-opencl $CLI_LEVEL --configdir "$OUT/cli-config" \
      --cachedir "$OUT/cli-cache" --conf plugins/imageio/format/jpeg/quality=95 >> "$D/cli.log" 2>&1
    cmp_rec X1 "$C" "$D/x_export.jpg" "$D/x_export_cli.jpg"
    # preview: a different input (the downscaled mipmap) by design, so this is
    # a measurement against darktable-cli's own downscaled export, not a check
    rm -f "$D/x_preview_cli.png"
    "$CLI" "$RAW" "$XMP" "$D/x_preview_cli.png" --width 1024 --height 1024 --hq false --core --disable-opencl $CLI_LEVEL \
      --configdir "$OUT/cli-config" --cachedir "$OUT/cli-cache" >> "$D/cli.log" 2>&1
    note "INFO X1 $C preview vs darktable-cli 1024 px export: $($CMP "$D/x_preview.ppm" "$D/x_preview_cli.png" --tolerance 255 2>&1)"
  fi
  # ---- P1a: Engine API v1 section 4 ----
  # driver checks, then darktable-cli renders every XMP the driver wrote and
  # must equal the bridge's own render of that state
  drv() { # test command title
    if DTB_TEST_CLASS="$CLASS" "$DTB" "$W" "$2" "$RAW" "$XMP" "$D" > "$D/$1.log" 2>&1; then
      pass "$1" "$C" "$3: $(grep '^RESULT' "$D/$1.log" | grep -v 'RESULT engine\|RESULT exit' | cut -d' ' -f2- | cut -c1-160 | tr '\n' ';')"
    else
      # brief P8a: darktable's crash handler names its backtrace file; the backtrace goes into the test's log
      bt=$(sed -n 's/^backtrace written to \(.*\)$/\1/p' "$D/$1.log" | tail -1)
      [ -n "$bt" ] && [ -f "$bt" ] && { echo "---- backtrace ($bt)"; cat "$bt"; } >> "$D/$1.log"
      fail "$1" "$C" "$3: $(grep '^FAIL' "$D/$1.log" | head -5 | tr '\n' ';') see $D/$1.log"
    fi
  }
  parity() { # test name
    if [ -f "$D/$2.xmp" ]; then
      cli "$RAW" "$D/$2.xmp" "$D/${2}_cli.png" "$D/cli.log"
      cmp_rec "$1" "$C" "$D/${2}_bridge.ppm" "$D/${2}_cli.png"
    else
      fail "$1" "$C" "$2.xmp was not written"
    fi
  }
  if want C1; then drv C1 api "engine_info, image_info, modules JSON"; fi
  if want C2; then
    drv C2 params "paths, types, ranges, params_set, grouping, reset"
    parity C2 params; parity C2 reset
  fi
  if want C3; then drv C3 undo "undo/redo"; parity C3 undo; fi
  if want C4; then
    drv C4 actions "module actions"
    # darktable-cli must find the LUT the driver set, in the same root folder
    if [ -f "$D/actions.xmp" ]; then
      rm -f "$D/actions_cli.png"
      "$CLI" "$RAW" "$D/actions.xmp" "$D/actions_cli.png" --core --disable-opencl $CLI_LEVEL --configdir "$OUT/cli-config" \
        --cachedir "$OUT/cli-cache" --conf "plugins/darkroom/lut3d/def_path=$D/luts" >> "$D/cli.log" 2>&1
      cmp_rec C4 "$C" "$D/actions_bridge.ppm" "$D/actions_cli.png"
    else
      fail C4 "$C" "actions.xmp was not written"
    fi
  fi
  if want C5; then drv C5 threads "set_threads, set_thread_cpus"; fi
  if want C6; then drv C6 readonly "read-only refusal"; fi
  if want C9; then drv C9 drag "a drag resynchronises one item; picture = fresh session"; parity C9 drag; fi
  if want C8; then
    drv C8 reopen "open(raw, NULL) is the default edit, open(raw, xmp) that XMP's edit"
    # the default edit as darktable-cli makes it from the RAW alone
    rm -f "$D/reopen_default_cli.png"
    "$CLI" "$RAW" "$D/reopen_default_cli.png" --core --disable-opencl --configdir "$OUT/cli-config" --cachedir "$OUT/cli-cache" \
      $CLI_LEVEL >> "$D/cli.log" 2>&1
    cmp_rec C8 "$C/default-edit-vs-cli" "$D/reopen_default_bridge.ppm" "$D/reopen_default_cli.png"
  fi
  if want C7; then
    drv C7 output "xmp_write, export, metadata_reload"
    # the default export (JPEG 95) and the 8-bit PNG decode as darktable-cli's
    rm -f "$D/c7_cli.png" "$D/c7_cli.jpg"
    if [ -f "$D/out.xmp" ]; then
      cli "$RAW" "$D/out.xmp" "$D/c7_cli.png" "$D/cli.log"
      cmp_rec C7 "$C" "$D/e_8.png" "$D/c7_cli.png" --tolerance 0
      "$CLI" "$RAW" "$D/out.xmp" "$D/c7_cli.jpg" --core --disable-opencl $CLI_LEVEL --configdir "$OUT/cli-config" \
        --cachedir "$OUT/cli-cache" --conf plugins/imageio/format/jpeg/quality=95 >> "$D/cli.log" 2>&1
      cmp_rec C7 "$C" "$D/e_default.jpg" "$D/c7_cli.jpg" --tolerance 0
    fi
  fi
  # ---- P1b part 1 (engine-api.md section 5) ----
  if want C10; then
    # a non-raw picture darktable reads: darktable-cli's own PNG of this image
    cp "$D/cli.png" "$D/nonraw.png" 2>/dev/null
    drv C10 e1 "undecodable files refused at open; truncated RAW; non-raw opens"
  fi
  if want C11; then
    drv C11 presets "presets: list, apply, store, rename, delete, import, export"
    parity C11 preset_builtin; parity C11 preset_user
    if "$DTB" "$W" persist "$RAW" presets "$D" > "$D/C11-persist.log" 2>&1; then
      pass C11 "$C" "presets kept in the configuration folder across processes"
    else
      fail C11 "$C" "presets lost across processes, see $D/C11-persist.log"
    fi
  fi
  if want C12; then
    # a public style: one of darktable's example styles (GPL-3.0, shipped with darktable)
    DTB_TEST_STYLE="${DTB_TEST_STYLE:-$DT_PREFIX/share/darktable/styles/examples_effects_day for twilight.dtstyle}" \
      drv C12 styles "styles: list, import, refuse, apply append/overwrite, create, delete"
    parity C12 style_append; parity C12 style_overwrite; parity C12 style_created; parity C12 style_default_append
    # darktable-cli applying the same style from the same database (a copy of the bridge's configuration
    # folder) during its export: --style is the append mode. It builds the history in the export path
    # (imageio.c dt_imageio_export_with_flags), the bridge as desktop does (common/styles.c
    # _styles_apply_to_image_ext); the two place a new instance at a different pipe position (exposure.1
    # before exposure in darktable-cli, after it on desktop), which changes the picture by at most 2
    # levels on the test images (P1b report). The exact check is the parity of the bridge's XMP above.
    rm -rf "$OUT/cli-config-style-$C"; cp -r "$W/config" "$OUT/cli-config-style-$C"
    rm -f "$D/style_cli_append.png" "$D/style_cli_overwrite.png"
    "$CLI" "$RAW" "$D/style_cli_append.png" --style "p1b public" --core --disable-opencl $CLI_LEVEL \
      --configdir "$OUT/cli-config-style-$C" --cachedir "$OUT/cli-cache" >> "$D/cli.log" 2>&1
    cmp_rec C12 "$C/bridge-append-vs-cli-style" "$D/style_default_append_bridge.ppm" "$D/style_cli_append.png" --tolerance 2 --mean-tolerance 0.5
    # --style-overwrite replaces the history with the style alone (no default edit): not desktop's overwrite
    "$CLI" "$RAW" "$D/style_cli_overwrite.png" --style "p1b public" --style-overwrite --core --disable-opencl $CLI_LEVEL \
      --configdir "$OUT/cli-config-style-$C" --cachedir "$OUT/cli-cache" >> "$D/cli.log" 2>&1
    note "INFO C12 $C bridge overwrite (default edit + style) vs darktable-cli --style-overwrite (style only): $($CMP "$D/style_default_append_bridge.ppm" "$D/style_cli_overwrite.png" --tolerance 255 2>&1)"
    if "$DTB" "$W" persist "$RAW" styles "$D" > "$D/C12-persist.log" 2>&1; then
      pass C12 "$C" "styles kept in the configuration folder across processes"
    else
      fail C12 "$C" "styles lost across processes, see $D/C12-persist.log"
    fi
  fi
  # brief P8b: a style tried on (l1 style previews) in a cancelled history group leaves no trace
  if want C60; then
    DTB_TEST_STYLE="${DTB_TEST_STYLE:-$DT_PREFIX/share/darktable/styles/examples_effects_day for twilight.dtstyle}" \
      drv C60 stylecancel "P8b style in a cancelled history group: history, tags and change time as before; kept: tagged; undo keeps the tag"
  fi
  # brief P9c: tone equalizer's mask histogram and auto buttons, saturation curve's and colour zones' histograms
  if want C61; then
    drv C61 p9cgraphs "P9c graph actions: tone equalizer mask histogram (256 bins, counts = pixels, deciles), auto exposure / contrast (off: switched on only; on: one item each, read back), saturation curve and colour zones histograms; nothing written by a histogram"
  fi
  # brief P10a: darktable's AI features in an engine built with USE_AI (DTA_AI=1); runs only when C62 is named,
  # with DTB_TEST_AI_MODELS naming a folder of .dtmodel files (the test raw only: one image is enough)
  if [ -n "$ONLY" ] && want C62 && [ "$C" = cr2 ]; then
    DTB_AI_MODELS_DIR="$D/ai-models" \
      drv C62 p10aai "P10a AI: models installed; object mask (synthetic disc IoU, test raw), RGB denoise, 2x upscale, raw denoise crop; ONNX Runtime per provider"
  fi
  # brief ai-tab-parity: desktop's preferences > AI (AI engines; only when named; no download: two small archives made here)
  if [ -n "$ONLY" ] && want C88 && [ "$C" = cr2 ]; then
    rm -rf "$D/aitab-models" "$D/aitab-archives"
    mkdir -p "$D/aitab-archives"
    python3 -I - "$D/aitab-archives" <<'PYEOF'
import json, sys, zipfile, os
d = sys.argv[1]
for mid, cfg in (("aitab-test-mask", {"id": "aitab-test-mask", "name": "aitab test mask", "task": "mask", "version": "2.0"}),
                 ("denoise-nind", {"id": "denoise-nind", "name": "denoise nind", "task": "denoise", "version": "0.5"})):
    with zipfile.ZipFile(os.path.join(d, mid + ".dtmodel"), "w") as z:
        z.writestr(mid + "/config.json", json.dumps(cfg))
PYEOF
    DTB_AI_MODELS_DIR="$D/aitab-models" DTB_TEST_AITAB_DIR="$D/aitab-archives" \
      drv C88 aitab "ai-tab-parity: imported model listed (name, version, origin file), per-task model on/off through plugins/ai/models/active, bad ids refused, provider auto/CPU, update required below min_version, delete"
    cp -f "$D/aitab.txt" "$OUT/" 2>/dev/null || true
  fi
  # brief P10b: the AI thread, raw denoise, object mask, RGB denoise (AI engines; only when named, with models)
  if [ -n "$ONLY" ] && want C63 && [ "$C" = cr2 ]; then
    DTB_AI_MODELS_DIR="$D/ai-models" \
      drv C63 p10bjobs "P10b AI thread: off and low-memory refusals; raw denoise of the whole raw while the engine thread renders; DNG imported, grouped, sidecar; RAW unchanged; DNG renders; cancel queued and mid-run"
  fi
  if [ -n "$ONLY" ] && want C64 && [ "$C" = cr2 ]; then
    DTB_AI_MODELS_DIR="$D/ai-models" \
      drv C64 p10bobject "P10b object mask: encode, tap, removing tap, commit as paths into exposure's mask (one undo step), XMP round trip"
  fi
  if [ -n "$ONLY" ] && want C66 && [ "$C" = cr2 ]; then
    DTB_AI_MODELS_DIR="$D/ai-models" \
      drv C66 p10bdenoise "P10b RGB denoise: TIFF of the export, imported and grouped; cancel mid-run writes nothing"
  fi
  # brief P10f: dtb_worker, the engine as a server's worker (export vs darktable-cli, progress, names, stop;
  # with DTB_TEST_AI_MODELS also raw denoise -> DNG, denoise, upscale); runs only when C65 is named
  if [ -n "$ONLY" ] && want C65; then
    if DTB_CLI="$CLI" python3 -I "$HERE/worker_test.py" "$BRIDGE_BUILD/dtb_worker" "$DT_PREFIX" "$D/worker" "$RAW" "$XMP" \
         "$D/cli.png" "$CLASS" ${DTB_TEST_AI_MODELS:-} > "$D/C65.log" 2>&1; then
      pass C65 "$C" "dtb_worker: $(grep -c '^PASS' "$D/C65.log") checks passed; $(grep '^NUMBERS' "$D/C65.log" | cut -c1-400)"
    else
      fail C65 "$C" "dtb_worker: $(grep '^FAIL' "$D/C65.log" | tr '\n' ';' | cut -c1-600) (see $D/C65.log)"
    fi
  fi
  if want C13; then
    drv C13 defedit "the default edit equals the bridge's reopened XMP of it"
    if [ -f "$D/fresh.xmp" ]; then
      rm -f "$D/fresh_cli.png"
      cli "$RAW" "$D/fresh.xmp" "$D/fresh_cli.png" "$D/cli.log"
      cmp_rec C13 "$C/default-edit-xmp-vs-cli" "$D/fresh_bridge.ppm" "$D/fresh_cli.png" --tolerance 0
    else
      fail C13 "$C" "fresh.xmp was not written"
    fi
  fi
  if want C14; then drv C14 actions2 "colorin profiles, denoise current, WB tuning, framing aspect, lens md"; parity C14 actions2; fi
  if want C16; then drv C16 times "per-module times of the last render"; fi
  # P1b part 2 (engine-api.md section 6)
  if want C17; then drv C17 bypass "a render that leaves one instance out"; fi
  if want C18; then drv C18 undohash "undo and redo keep the XMP's history hashes"; fi
  if want C19; then drv C19 pickers "colour pickers, histogram, picker actions"; fi
  if want C20; then drv C20 coords "coordinates between the original and the picture"; fi
  if want C21; then
    drv C21 blend "blending: get, set, validation, grouping"
    parity C21 blend_uniform; parity C21 blend_parametric; parity C21 blend_lab
  fi
  if want C22; then
    drv C22 masks "drawn masks: create, attach, share, edit, delete, reopen"
    parity C22 masks_drawn; parity C22 masks_duplicate; parity C22 masks_shared; parity C22 masks_edited
  fi
  if want C24; then drv C24 maskshow "mask display overlay"; fi
  if want C68; then
    # P12d: a stalled view names itself (PROGRESS lines go unbuffered to the log)
    if DTB_TEST_CLASS="$CLASS" timeout 900 "$DTB" "$W" moduleview "$RAW" "$XMP" "$D" > "$D/C68.log" 2>&1; then
      pass C68 "$C" "module views: $(grep '^RESULT' "$D/C68.log" | grep -v 'RESULT engine\|RESULT exit' | cut -d' ' -f2- | cut -c1-160 | tr '\n' ';')"
    else
      fail C68 "$C" "module views (exit $?): $(grep '^FAIL' "$D/C68.log" | head -5 | tr '\n' ';') last: $(grep '^PROGRESS' "$D/C68.log" | tail -1) see $D/C68.log"
    fi
  fi
  # brief P3d stage 2a (engine-api.md 6.9): one item per shape and brush session, the mask tree, parametric elements
  if want C26; then
    drv C26 masktree "mask tree: one-step shapes, history groups, tree editing, parametric elements, reopen"
    parity C26 masktree_difference; parity C26 masktree_groups; parity C26 masktree_parametric
  fi
  # brief P3g (engine-api.md 6.10): export progress events and cancel; the export equals darktable-cli's
  # brief P3n (engine-api.md 6.11): rotate and perspective's structure, selection, fit, crop drag, round trip
  if want C33; then
    drv C33 perspective "perspective guides: rectangle, lines found (each enhancement), drawn lines, selection, fits, crop drag, focus, undo, XMP"
    for f in p3n_rect_fit p3n_drawn_fit p3n_found_fit p3n_crop; do parity C33 $f; done
  fi
  # brief P4a (engine-api.md 10): memory held, trim levels keep the edit and give the same renders
  if want C34; then
    drv C34 memory "memory: info, trim levels 1 and 2 keep history, parameters and undo; renders after a trim equal the ones before"
    cp -f "$D/p4a_memory.txt" "$OUT/" 2>/dev/null || true
  fi
  # brief P4b (engine-api.md 11): start-up options, resources, switching photos with 3 and 1 inputs kept
  # brief P11e: the pixel workflow preference picks the tone mapper of a photo without an edit
  if want C67; then
    drv C67 p11eworkflow "P11e: auto-apply pixel workflow defaults set through the bridge: filmic or sigmoid on a photo without an edit, unknown values refused"
  fi
  # brief X8: desktop preferences that change what the engine computes or writes (whitelisted darktablerc keys)
  if want C82; then drv C82 x8conf "X8 preferences: refusals, keys read back, scaling interpolator changes a scaled render, compress_xmp_tags never/always, omit_tag_hierarchy"; fi
  if want C35; then
    drv C35 resources "resources: options refused when wrong, resource values and cache sizes reach darktable, OpenCL not allowed; back to a photo with 3 inputs kept: no new decode, same renders"
    drv C35 resources1 "resources: back to a photo with 1 input kept decodes it again, same renders"
    for k in 3 1; do cp -f "$D/p4b_resources_$k.txt" "$OUT/p4b_resources_${k}_$C.txt" 2>/dev/null || true; done
  fi
  # brief P4b: OpenCL allowed and switched on (a device only where the runner has one, e.g. PoCL); one camera
  if want C36 && [ "$C" = cr2 ]; then
    # bounded: PoCL compiles darktable's kernels on the runner's CPU at the first switch on (minutes)
    t36=$(date +%s)
    # darktable's own OpenCL log (-d opencl) goes into C36.log
    if DTB_DT_DEBUG=opencl DTB_TEST_CLASS="$CLASS" timeout 2400 "$DTB" "$W" opencl "$RAW" "$XMP" "$D" > "$D/C36.log" 2>&1; then
      pass C36 "$C" "OpenCL opt-in: started on request; no device = the CPU's picture byte for byte; a device = PSNR against the CPU; off again = the CPU's picture: $(grep '^RESULT' "$D/C36.log" | grep -v 'RESULT engine\|RESULT exit' | cut -d' ' -f2- | tr '\n' ';') ($(( $(date +%s) - t36 )) s)"
    else
      rc36=$?
      fail C36 "$C" "OpenCL opt-in: $( [ $rc36 = 124 ] && echo 'timed out after 2400 s; ')$(grep '^FAIL' "$D/C36.log" | head -5 | tr '\n' ';') see $D/C36.log"
    fi
    cp -f "$D/p4b_opencl.txt" "$OUT/" 2>/dev/null || true
  fi
  # brief P4c: retouch's focus shows the uncropped picture; a heal spot outside the crop survives the XMP
  if want C37; then
    drv C37 rtfocus "retouch focus: uncropped picture, frame, sizes, coordinates, pause/resume, no history; heal outside the crop, round trip"
    parity C37 p4c_focus
  fi
  # brief P4c: module picks carry the working profile and rgb curve's picker_scale values
  if want C38; then drv C38 pickwork "pick: working profile (Rec 2020, linear Rec 709) and picker_scale values against the formulas"; fi
  # brief P4c: diffuse's built-in presets by their stored names
  # brief P6a: white balance's settings list and fine tuning; graduated density's offset slider
  if want C41; then drv C41 wbsettings "white balance settings list: desktop's order, one current entry, camera presets and every fine-tuning step against wb_presets.json, finetune range"; parity C41 p6a_wb; fi
  if want C42; then drv C42 gradoffset "graduated density offset written as the slider writes it"; parity C42 p6a_grad; fi
  if want C44; then
    drv C44 lut3dfiles "LUT folder from dtb_lut_folder_set; .cube, .3dl, Hald .png by relative path; refusals; missing file = pass-through, read again when back"
    # darktable-cli with the same folder and the same relative paths (p6b_missing: the file is missing there too)
    for n in p6b_cube p6b_3dl p6b_png p6b_missing; do
      if [ -f "$D/$n.xmp" ]; then
        rm -f "$D/${n}_cli.png"
        "$CLI" "$RAW" "$D/$n.xmp" "$D/${n}_cli.png" --core --disable-opencl $CLI_LEVEL --configdir "$OUT/cli-config" \
          --cachedir "$OUT/cli-cache" --conf "plugins/darkroom/lut3d/def_path=$D/p6b_luts" >> "$D/cli.log" 2>&1
        cmp_rec C44 "$C" "$D/${n}_bridge.ppm" "$D/${n}_cli.png"
      else
        fail C44 "$C" "$n.xmp was not written"
      fi
    done
  fi
  # brief P6d (engine-api.md 5.4): lens correction's camera and lens by hand, focal length, aperture, distance
  if want C45; then
    drv C45 lensbyhand "lens by hand: camera and lens lists, find_cameras / find_lenses on Exif, get_state, set_camera, set_lens, set_value, one history item each, undo, XMP round trip, render against the module off"
    parity C45 p6d_lens
  fi
  # brief P6e (engine-api.md 5.4): framing's and watermark's colours, pickers, watermark files, fonts, text
  if want C46; then
    drv C46 colordialog "colour dialog writes (no drift, one item), framing and watermark pickers, watermark files, fonts, file/text/font/colour/alignment, text draws pixels, XMP round trip"
    parity C46 p6e_watermark
  fi
  # brief P6f: the graph editors' curves of five modules, each against darktable-cli
  if want C47; then
    drv C47 graphs "graph editors' curves: base curve, saturation curve, lowlight, raw denoise, denoise (profiled) wavelets: one item, read back, render differs from the default curve, XMP round trip"
    for m in basecurve satcurvergb lowlight rawdenoise denoiseprofile; do parity C47 "p6f_$m"; done
  fi
  # brief P6g: the auto, analyze and picker actions and graduated density's line through the API, each against
  # darktable-cli. spektrafilm's pickers need its data pack: DTA_SF_XDG (a data dir with darktable/spektrafilm) is
  # given to the bridge and to darktable-cli for this test only
  if want C49; then
    sf_old="${XDG_DATA_HOME-__unset__}"
    if [ -n "${DTA_SF_XDG:-}" ]; then export XDG_DATA_HOME="$DTA_SF_XDG"; fi
    drv C49 p6gactions "P6g actions: levels and basic adjustments auto, colour harmonizer analyze, color balance pickers with patches, spektrafilm pickers, graduated density line: one item, values read back, render changes, repeatable, XMP round trip"
    for x in "$D"/p6g_*.xmp; do [ -f "$x" ] && parity C49 "$(basename "$x" .xmp)"; done
    if [ "$sf_old" = __unset__ ]; then unset XDG_DATA_HOME; else export XDG_DATA_HOME="$sf_old"; fi
  fi
  # brief P6h: one history item per action (module off), graduated density's new line
  if want C50; then
    drv C50 p6hhistory "P6h: rgb levels, levels, basic adjustments auto and colour harmonizer analyze on a module that is off are one item and one undo step; an action in the app's group; graduated density's new line one item"
    for x in "$D"/p6h_*.xmp; do [ -f "$x" ] && parity C50 "$(basename "$x" .xmp)"; done
  fi
  # brief P6h: the colour checker and negadoctor's pickers, also on the synthetic pictures of
  # tools/p6h-synthetic-images.py (made once per run)
  p6h_images() { # made once per run
    if [ ! -f "$OUT/p6h-images/corners.txt" ]; then
      # the darktable source the bridge was built against (its chart definitions)
      p6h_src=$(sed -n 's/^DT_SOURCE_DIR:PATH=//p' "$BRIDGE_BUILD/CMakeCache.txt")
      # a cached build without its source: the pinned submodule, if checked out
      [ -f "$p6h_src/src/common/colorchecker.h" ] || p6h_src="$HERE/../../upstream/darktable"
      # brief P8a: a cached build on a runner without the source or the submodule (g0 on a cache hit): fetch the pinned
      # source once for the chart definitions (C51 to C53 failed for lack of their images otherwise)
      if [ ! -f "$p6h_src/src/common/colorchecker.h" ]; then
        "$HERE/../../tools/fetch-darktable.sh" "$OUT/p6h-darktable-src" > "$OUT/p6h-fetch.log" 2>&1 || true
        p6h_src="$OUT/p6h-darktable-src"
      fi
      python3 -I "$HERE/../../tools/p6h-synthetic-images.py" "$p6h_src" "$OUT/p6h-images" > "$OUT/p6h-corners.txt" 2>&1 \
        && mv "$OUT/p6h-corners.txt" "$OUT/p6h-images/corners.txt"
    fi
    export DTB_P6H_IMAGES="$OUT/p6h-images"
  }
  if want C51; then
    p6h_images
    drv C51 p6hchecker "P6h colour checker: chart list, box, calibrate (one item), accept (one item, matrix as answered), validate; synthetic chart dE lowered"
    for x in "$D"/p6h_checker*.xmp; do [ -f "$x" ] && parity C51 "$(basename "$x" .xmp)"; done
  fi
  if want C52; then
    p6h_images
    drv C52 p6hnega "P6h negadoctor's seven pickers: one item each, values read back, render changes; synthetic negative"
    for x in "$D"/p6h_nega_raw.xmp; do [ -f "$x" ] && parity C52 "$(basename "$x" .xmp)"; done
  fi
  # brief P6h item 6: diffuse's render time with 4 and 8 threads (clamped to the machine's cores); a measurement
  # brief P6i: liquify's nodes through the API (C55); a liquify history written outside the bridge (C57)
  if want C55; then
    drv C55 p6iliquify "P6i liquify: add point, line, curve, move every handle, warp and node types, segments, add and delete nodes and paths: one item each, read back, render changes, 100-node limit, XMP round trip"
    for x in "$D"/p6i_*.xmp; do
      case "$(basename "$x")" in p6i_roundtrip.xmp|p6i_hand.xmp) ;; *) [ -f "$x" ] && parity C55 "$(basename "$x" .xmp)" ;; esac
    done
  fi
  if want C57; then
    # tools/p6i-liquify-xmp.py: the test edit with one liquify item (a point, a line, a curve) appended
    if python3 -I "$HERE/../../tools/p6i-liquify-xmp.py" write "$XMP" "$D/p6i_handwritten.xmp" > "$D/C57-gen.log" 2>&1; then
      if DTB_TEST_CLASS="$CLASS" "$DTB" "$W" p6ihand "$RAW" "$D/p6i_handwritten.xmp" "$D" > "$D/C57.log" 2>&1; then
        pass C57 "$C" "P6i hand-written liquify XMP: $(grep '^RESULT' "$D/C57.log" | grep -v 'RESULT engine\|RESULT exit' | cut -d' ' -f2- | tr '\n' ';')"
      else
        fail C57 "$C" "$(grep '^FAIL' "$D/C57.log" | head -5 | tr '\n' ';') see $D/C57.log"
      fi
      # the bridge's XMP keeps liquify's parameters byte for byte
      if python3 -I "$HERE/../../tools/p6i-liquify-xmp.py" compare "$D/p6i_handwritten.xmp" "$D/p6i_hand.xmp" >> "$D/C57.log" 2>&1; then
        pass C57 "$C" "liquify parameters after the bridge's XMP write: $(tail -1 "$D/C57.log")"
      else
        fail C57 "$C" "liquify parameters changed by the round trip: $(tail -1 "$D/C57.log")"
      fi
      # darktable-cli on the hand-written file and on the bridge's file: both equal the bridge's render
      cli "$RAW" "$D/p6i_handwritten.xmp" "$D/p6i_handwritten_cli.png" "$D/cli.log"
      cmp_rec C57 "$C" "$D/p6i_hand_bridge.ppm" "$D/p6i_handwritten_cli.png"
      parity C57 p6i_hand
    else
      fail C57 "$C" "tools/p6i-liquify-xmp.py failed: $(tail -2 "$D/C57-gen.log" | tr '\n' ';')"
    fi
  fi
  if want C54; then drv C54 p6hdiffuse "P6h diffuse with 4 and 8 threads asked (times of this machine)"; fi
  # brief P8a: metadata without a session (the lighttable): written through darktable's XMP writer, read back by darktable
  # DTB_TIMING: the bridge's step times of dtb_metadata_set go to the log (where the time per photo goes)
  if want C59; then export DTB_TIMING=1; drv C59 p8ameta "P8a metadata without a session: rating, labels, tags, six fields written and read back, history kept, refusals, guard, time per photo"; unset DTB_TIMING; fi
  # brief X2: the lighttable's actions on closed photos (rotation, load sidecar, monochrome, geo, details, metadata preferences)
  if want C70; then drv C70 x2lighttable "X2 lighttable actions: flip items and size, load sidecar, monochrome through the XMP tag, geo, version name, details, metadata preferences, RAW unchanged"; fi
  # brief X4: the tag dictionary's category, private and synonyms in data.tags, honoured by darktable's export
  # 5.8 parity: variables expanded by darktable ($(TITLE), $(TAGS), GPS) and calculated metadata at export
  if want C94; then drv C94 x58export "5.8 export leftovers: metadata tag list, TITLE / TAGS / GPS / SEQUENCE expanded by darktable, refusals, calculated metadata in the exported file, RAW unchanged"; fi
  if want C72; then drv C72 x4tags "X4 tag properties: refusals, set and read back, export honours category / private / synonyms with the metadata flags, cleared, RAW unchanged"; fi
  # brief X5: styles and presets as desktop's dialogs change them
  if want C74; then drv C74 x5styles "X5 styles: export to .dtstyle (desktop's file, refusals, overwrite, import round trip), edit (rename keeps the module order, description, items, order off/on), duplicate, refusals change nothing"; fi
  if want C75; then drv C75 x5presets "X5 presets: edit preset fields read back, fits follows the filter, refusals, auto-apply on a photo without an edit (on, off, other camera)"; fi
  # brief X6: the darkroom's viewing aids (clipping and raw overexposed indicators, focus peaking) for one render
  if want C76; then drv C76 x6display "X6 display option: refusals, clipping indicator, raw overexposed indicator (preview and region), focus peaking; plain renders and the session unchanged after each"; fi
  if want C78; then drv C78 x7raster "X7 raster masks: sources offered, raster element added and read back, render follows the source mask, inverted, refusals, undo, XMP round trip; blend fulcrum shown and reset as desktop"; fi
  # 5.8 parity: filmic rgb's curve graph
  if want C89; then drv C89 x10filmic "filmic rgb curve graph: 256 points, non-decreasing in 0..1, nodes on the curve, latitude inside, no history, higher contrast steeper"; fi
  # 5.8 parity: colour harmonizer's vectorscope link
  if want C90; then drv C90 x10harmony "colour harmonizer vectorscope link: import sets rule and anchor (history), read back within a degree, refusals change nothing"; fi
  if want C79; then drv C79 x7curve "X7 AgX curve graph: 201 points, non-decreasing in 0..1, pivot on the curve, EV range, no history, higher contrast steeper"; fi
  if want C80; then drv C80 x7icc "X7 user ICC files: added to the profile lists without a restart, bad file refused, listed once in colorin and colorout, chosen as export profile"; fi
  # darktable 5.8 parity: color mapping's acquire as source / target and its cluster graphs
  if want C91; then drv C91 cmclusters "colour mapping: acquire source and target (clusters, 3x3 grids, weights), clusters writes nothing, number of clusters clears both, remembered source taken with a target, refusals"; fi
  # brief X9: geotagging's date/time (apply offset / apply date/time) through dtb_metadata_set
  if want C84; then drv C84 x9datetime "X9 capture date/time: RAW's own read, written to the sidecar, read back by metadata_get, a session and a new import; milliseconds; with geo; refusals change nothing; RAW unchanged"; fi
  if want C92; then drv C92 dt58composite "DT58 composite: another photo as overlay through set_image, image read back, brighter render, self refused, opacity 0, corner placement, XMP round trip, clear and undo"; fi
  # darktable 5.8: external raster masks' import into the .dtdata sidecar and vectorize
  if want C93; then drv C93 x58raster "5.8 raster file: info none, bad file refused, PFM imported into the .dtdata sidecar (one history item), info present, vectorize adds paths (one history item), undo"; fi
  if want C39; then drv C39 diffpreset "diffuse built-in presets listed as stored (_builtin_ prefix), lens deblur | medium applied by that name"; fi
  # brief P5a: every module of the pipe switched on with its defaults, one at a time, bridge vs darktable-cli
  # (one Bayer and one X-Trans image). p5a_hook.sh renders and compares after each module. If the bridge stops
  # (a crash), the module it was rendering is recorded and the command starts again after it.
  # About 35 minutes on the CI runner: runs only when C40 is named (engine bumps, module work), not in the full suite.
  if [ -n "$ONLY" ] && want C40 && [ "$C" != arw ]; then
    R="$OUT/p5a_renders_$C.txt"; : > "$R"; rm -f "$D/p5a_progress.txt" "$D"/C40-run*.log
    export P5A_CLI="$CLI" P5A_RAW="$RAW" P5A_RES="$R" P5A_CMP="$HERE/compare.py" P5A_LOG="$D/C40-cli.log" \
      P5A_CONFIG="$OUT/cli-config" P5A_CACHE="$OUT/cli-cache" P5A_LEVEL="$CLI_LEVEL"
    t40=$(date +%s); run=0; done40=0
    while [ $run -lt 12 ] && [ $done40 = 0 ]; do
      run=$((run + 1))
      DTB_TEST_CLASS="$CLASS" DTB_TEST_P5A_HOOK="sh $HERE/p5a_hook.sh" DTB_TEST_P5A_SKIP="$D/p5a_progress.txt" \
        timeout 3600 "$DTB" "$W" modaudit "$RAW" "$XMP" "$D" > "$D/C40-run$run.log" 2>&1
      if grep -q '^RESULT modaudit' "$D/C40-run$run.log"; then done40=1; break; fi
      last=$(grep '^start ' "$D/p5a_progress.txt" 2>/dev/null | tail -1 | cut -d' ' -f2)
      [ -n "$last" ] || break
      if ! grep -q "^end $last " "$D/p5a_progress.txt"; then
        echo "end $last crashed" >> "$D/p5a_progress.txt"
        echo "$last 3 the bridge stopped while switching it on or rendering it: $(grep '^FAIL' "$D/C40-run$run.log" | head -1) (C40-run$run.log)" >> "$R"
      fi
    done
    cat "$D"/C40-run*.log > "$D/C40.log"
    cp -f "$D/p5a_modules.json" "$OUT/p5a_modules_$C.json" 2>/dev/null
    grep '^RESULT module' "$D/C40.log" > "$OUT/p5a_results_$C.txt"
    same=$(awk '$2 == 0' "$R" | wc -l); differ=$(awk '$2 == 1' "$R" | wc -l)
    nocli=$(awk '$2 == 2' "$R" | wc -l); crashed=$(awk '$2 == 3' "$R" | wc -l)
    info="$(grep '^RESULT modaudit' "$D/C40.log" | tail -1 | cut -d' ' -f3-); renders: $same same, $differ differ, $nocli without a darktable-cli picture, $crashed stopped the bridge; $run run(s), $(( $(date +%s) - t40 )) s"
    if [ $done40 = 1 ] && ! grep -q '^FAIL' "$D/C40.log" && [ "$differ" = 0 ] && [ "$nocli" = 0 ] && [ "$crashed" = 0 ]; then
      pass C40 "$C" "every module with its defaults: $info"
    else
      fail C40 "$C" "every module with its defaults: $info; $(awk '$2 != 0 {print $1}' "$R" | tr '\n' ' ')$(grep '^FAIL' "$D/C40.log" | head -3 | tr '\n' ';') see $R"
    fi
  fi
  # brief P4d: the app's library choice is honoured (the runner's OpenCL library by absolute path); one camera
  if want C4d && [ "$C" = cr2 ]; then
    t37=$(date +%s)
    ocl=$(ldconfig -p 2>/dev/null | awk '/libOpenCL\.so\.1 .*x86-64/ {print $NF; exit}')
    if DTB_TEST_OCL_LIB="$ocl" DTB_TEST_CLASS="$CLASS" timeout 2400 "$DTB" "$W" opencl_lib "$RAW" "$XMP" "$D" > "$D/C4d.log" 2>&1 \
       && grep -q "^\[opencl_init\] FINALLY" "$D/C4d.log"; then
      pass C4d "$C" "OpenCL library from the app ($ocl after a missing path): tried in order, handed to darktable, opened, device found, log caught and still on stdout: $(grep '^RESULT' "$D/C4d.log" | grep -v 'RESULT engine\|RESULT exit' | cut -d' ' -f2- | tr '\n' ';') ($(( $(date +%s) - t37 )) s)"
    else
      fail C4d "$C" "OpenCL library from the app ($ocl): $(grep '^FAIL' "$D/C4d.log" | head -5 | tr '\n' ';')$(grep -q '^\[opencl_init\] FINALLY' "$D/C4d.log" || echo ' darktable log not on stdout;') see $D/C4d.log"
    fi
    cp -f "$D/p4d_opencl.txt" "$D/C4d.log" "$OUT/" 2>/dev/null || true
  fi
  # brief X8b: OpenCL scheduling profile and fast mode applied by darktable's OpenCL (the runner's library, as C4d); one camera
  if want C86 && [ "$C" = cr2 ]; then
    ocl=$(ldconfig -p 2>/dev/null | awk '/libOpenCL\.so\.1 .*x86-64/ {print $NF; exit}')
    if DTB_TEST_OCL_LIB="$ocl" DTB_TEST_CLASS="$CLASS" timeout 2400 "$DTB" "$W" x8bopencl "$RAW" "$XMP" "$D" > "$D/C86.log" 2>&1; then
      pass C86 "$C" "OpenCL scheduling profile and fast mode: $(grep '^RESULT' "$D/C86.log" | grep -v 'RESULT engine\|RESULT exit' | cut -d' ' -f2- | tr '\n' ';')"
    else
      fail C86 "$C" "OpenCL scheduling profile and fast mode: $(grep '^FAIL' "$D/C86.log" | head -5 | tr '\n' ';') see $D/C86.log"
    fi
    cp -f "$D/x8b_opencl.txt" "$D/C86.log" "$OUT/" 2>/dev/null || true
  fi
  if want C32; then
    drv C32 retouch "retouch shapes: each algorithm and shape, source, settings, remove, reopen, wavelet kept; colour look up table"
    for f in p3m_shapes p3m_source p3m_settings p3m_removed p3m_wavelet p3m_lut_changed p3m_lut_added p3m_lut_reset p3m_lut_deleted; do parity C32 $f; done
  fi
  if want C27; then
    drv C27 exportprog "export progress in order to 100 %, cancel leaves no file"
    if [ -f "$D/p3g_export.jpg" ]; then
      rm -f "$D/p3g_export_cli.jpg"
      "$CLI" "$RAW" "$XMP" "$D/p3g_export_cli.jpg" --core --disable-opencl $CLI_LEVEL --configdir "$OUT/cli-config" \
        --cachedir "$OUT/cli-cache" --conf plugins/imageio/format/jpeg/quality=95 >> "$D/cli.log" 2>&1
      cmp_rec C27 "$C" "$D/p3g_export.jpg" "$D/p3g_export_cli.jpg"
      # the same pixels: a second export, the export after the cancels, dtb_export without progress
      for f in p3g_control p3g_again p3g_plain; do
        if [ -f "$D/$f.jpg" ]; then cmp_rec C27 "$C" "$D/$f.jpg" "$D/p3g_export.jpg"; else fail C27 "$C" "$f.jpg was not written"; fi
      done
    else
      fail C27 "$C" "p3g_export.jpg was not written"
    fi
  fi
  # brief P3h (engine-api.md 8): render option history_end equals goto + render + goto back
  if want C28; then
    drv C28 snaphist "render another history position without moving the history end"
    # which live picture is right: before or after a reload, against darktable-cli of the XMP of that state
    parity C28 p3h_first_before_reload; parity C28 p3h_first_after_reload
    # the session after history_goto(1) and back against darktable-cli of the state before it
    [ -f "$D/p3h_first_before_reload_cli.png" ] && cmp_rec C28 "$C" "$D/p3h_first_after_reload_bridge.ppm" "$D/p3h_first_before_reload_cli.png"
    parity C28 p3h_before_reload; parity C28 p3h_after_reload
    # T1: masks above the history end across undo, redo and compress: the XMP written after each against darktable-cli
    drv C28b undomask "a drawn mask above the history end survives undo, redo and compress"
    for f in t1_undo_after t1_redo_after t1_compress_below t1_compress_first; do parity C28b $f; done
  fi
  # brief P3j (engine-api.md 9): copy and selective paste of the history
  if want C29; then
    drv C29 copypaste "copy all/parts, paste append/overwrite onto the open photo and onto XMP files"
    # targets are byte copies of the RAW, so darktable-cli renders their XMP with the test RAW
    parity C29 p3j_b_overwrite; parity C29 p3j_c_append
    # every item copied and pasted with overwrite: the same pixels as the source
    [ -f "$D/p3j_b2_parts_overwrite_bridge.ppm" ] && cmp_rec C29 "$C" "$D/p3j_b2_parts_overwrite_bridge.ppm" "$D/p3j_a_bridge.ppm"
    # for information: a plain copy leaves the unsafe modules (white balance ...) at the target's own
    [ -f "$D/p3j_b_overwrite_bridge.ppm" ] && echo "C29 $C info plain copy vs source: $($CMP "$D/p3j_b_overwrite_bridge.ppm" "$D/p3j_a_bridge.ppm" 2>&1)" >> "$OUT/comparisons.txt"
    # the reference: desktop's own dt_history_copy_and_paste_on_image on plain library images (dtb_p3jref), the
    # same pastes as the bridge's step 3 (selective copy of the new instance, append onto C) and step 4 (plain copy
    # of A, append onto the C of step 3); the bridge's XMP must equal it (p3j_xmp_compare.py)
    PR=$(grep '^RESULT items' "$D/C29.log" | sed -n 's/.*priority \([0-9]*\).*/\1/p')
    EXT="${RAW##*.}"
    if [ -n "$PR" ] && [ -f "$D/p3j_a.xmp" ] && [ -f "$D/p3j_c_append.xmp" ] && [ -f "$D/p3j_c_pasted.xmp" ]; then
      cp "$RAW" "$D/p3j_cref1.$EXT"; cp "$RAW" "$D/p3j_cref2.$EXT"
      if timeout 900 "$BRIDGE_BUILD/tests/dtb_p3jref" "$W-p3jref1" "$RAW" "$D/p3j_a.xmp" "$D/p3j_cref1.$EXT" "$XMP" \
           "$D/p3j_c_append_ref.xmp" exposure "$PR" > "$D/C29-ref-parts.log" 2>&1; then
        cmp_xmp() { r=$(python3 -I "$HERE/p3j_xmp_compare.py" "$1" "$2" 2>&1); s=$?
          echo "C29 $C $(basename "$1") vs $(basename "$2"): $r" >> "$OUT/comparisons.txt"
          if [ $s -eq 0 ]; then pass C29 "$C" "$3: $r"; else fail C29 "$C" "$3: $r"; fi; }
        cmp_xmp "$D/p3j_c_pasted.xmp" "$D/p3j_c_append_ref.xmp" "selective append onto C (XMP written) vs desktop's path"
        cmp_xmp "$D/p3j_c_append.xmp" "$D/p3j_c_append_ref-reloaded.xmp" "C opened from it and saved vs desktop's path read back"
        if timeout 900 "$BRIDGE_BUILD/tests/dtb_p3jref" "$W-p3jref2" "$RAW" "$D/p3j_a.xmp" "$D/p3j_cref2.$EXT" "$D/p3j_c_append.xmp" \
             "$D/p3j_c_open_paste_ref.xmp" all > "$D/C29-ref-all.log" 2>&1; then
          # the open photo is read back after the paste, as desktop's darkroom does (dt_dev_reload_history_items)
          cmp_xmp "$D/p3j_c_open_paste.xmp" "$D/p3j_c_open_paste_ref-reloaded.xmp" "paste onto the open photo vs desktop's path read back"
        else
          fail C29 "$C" "reference (plain copy) failed: $(grep '^FAIL' "$D/C29-ref-all.log" | head -2 | tr '\n' ';')"
        fi
      else
        fail C29 "$C" "reference (selective copy) failed: $(grep '^FAIL' "$D/C29-ref-parts.log" | head -2 | tr '\n' ';')"
      fi
    else
      fail C29 "$C" "no reference: the bridge test wrote no p3j_a.xmp / p3j_c_append.xmp or no priority"
    fi
    rm -f "$D"/p3j_b.* "$D"/p3j_b2.* "$D"/p3j_c.* "$D"/p3j_d.* "$D"/p3j_cref1.* "$D"/p3j_cref2.* 2>/dev/null
  fi
  # brief P3l: styles and presets shared through LightPhotoLibrary (PLAN.md 4.5); once, on the first image
  if want C31 && [ -z "${C31_DONE:-}" ]; then
    C31_DONE=1
    DTB_TEST_R11="$HERE/../../docs/design/R11-hash-vectors.json" drv C31 shared "R11: hash vectors, snapshot, apply, refuse, delete"
  fi
  # brief P6h: the colour checker against darktable's process(), negadoctor's pickers against its callback
  if want C53; then
    if timeout 1800 "$BRIDGE_BUILD/tests/dtb_pickref" "$W-pickref8" "$RAW" "$XMP" "$D" p6h > "$D/C53.log" 2>&1; then
      pass C53 "$C" "P6h checker and negadoctor vs darktable's own code: $(grep '^RESULT p6h worst' "$D/C53.log" | cut -d' ' -f3-)"
    else
      fail C53 "$C" "$(grep '^FAIL' "$D/C53.log" | head -5 | cut -c1-300 | tr '\n' ';') see $D/C53.log"
    fi
  fi
  # brief P6i: liquify's actions against desktop's own mouse callbacks
  if want C56; then
    if timeout 1800 "$BRIDGE_BUILD/tests/dtb_pickref" "$W-pickref9" "$RAW" "$XMP" "$D" p6i > "$D/C56.log" 2>&1; then
      pass C56 "$C" "P6i liquify vs desktop's callbacks: $(grep '^RESULT p6i worst' "$D/C56.log" | cut -d' ' -f3-)"
    else
      fail C56 "$C" "$(grep '^FAIL' "$D/C56.log" | head -5 | cut -c1-300 | tr '\n' ';') see $D/C56.log"
    fi
  fi
  # brief P3c deliverable 6: the picker actions' arithmetic against darktable's own callbacks, compiled verbatim
  # brief P6a: the new pickers and buttons against darktable's own callbacks (dtb_pickref p6a)
  if want C43; then
    if timeout 1200 "$BRIDGE_BUILD/tests/dtb_pickref" "$W-pickref6" "$RAW" "$XMP" "$D" p6a > "$D/C43.log" 2>&1; then
      pass C43 "$C" "P6a picker and button actions vs darktable's callbacks: $(grep '^RESULT all' "$D/C43.log" | cut -d' ' -f5-); $(grep '^RESULT wb presets' "$D/C43.log" | cut -d' ' -f4-)"
    else
      fail C43 "$C" "$(grep '^FAIL' "$D/C43.log" | head -5 | cut -c1-300 | tr '\n' ';') see $D/C43.log"
    fi
  fi
  # brief P6g: the P6g actions against darktable's own functions (dtb_pickref p6g)
  if want C48; then
    sf_old="${XDG_DATA_HOME-__unset__}"
    if [ -n "${DTA_SF_XDG:-}" ]; then export XDG_DATA_HOME="$DTA_SF_XDG"; fi
    if timeout 1800 "$BRIDGE_BUILD/tests/dtb_pickref" "$W-pickref7" "$RAW" "$XMP" "$D" p6g > "$D/C48.log" 2>&1; then
      pass C48 "$C" "P6g actions vs darktable's functions: $(grep '^RESULT all' "$D/C48.log" | cut -d' ' -f3-)"
    else
      fail C48 "$C" "$(grep '^FAIL' "$D/C48.log" | head -5 | cut -c1-300 | tr '\n' ';') see $D/C48.log"
    fi
    if [ "$sf_old" = __unset__ ]; then unset XDG_DATA_HOME; else export XDG_DATA_HOME="$sf_old"; fi
  fi
  if want C25; then
    if timeout 900 "$BRIDGE_BUILD/tests/dtb_pickref" "$W-pickref" "$RAW" "$XMP" "$D" > "$D/C25.log" 2>&1; then
      pass C25 "$C" "picker actions vs darktable's callbacks: $(grep '^RESULT all' "$D/C25.log" | cut -d' ' -f4-)"
    else
      fail C25 "$C" "$(grep '^FAIL' "$D/C25.log" | head -5 | cut -c1-300 | tr '\n' ';') see $D/C25.log"
    fi
  fi
done

# C15 once: the engine on its own thread, the process's CPU set changing under it
if want C15; then
  if "$DTB" "$OUT/cpus-work" cpus > "$OUT/C15.log" 2>&1; then
    pass C15 all "$(grep '^RESULT' "$OUT/C15.log" | cut -d' ' -f2- | tr '\n' ';')"
  else
    fail C15 all "$(grep '^FAIL' "$OUT/C15.log" | head -3 | tr '\n' ';') see $OUT/C15.log"
  fi
  # point 3: started with one CPU allowed (GCC's libgomp on Linux counts the mask at load)
  if command -v taskset > /dev/null; then
    note "INFO C15 started with CPU 0 only (Linux, libgomp): $(taskset -c 0 "$DTB" "$OUT/cpus-work1" api "$TESTS/images/mire1.cr2" "$TESTS/0001-exposure/exposure.xmp" "$OUT" 2>/dev/null | grep '^RESULT engine darktable')"
  fi
fi

# C23 once: XMPs with masks made by desktop darktable (darktable-tests, on the
# cr2): listed and rendered through the bridge as darktable-cli renders them,
# and the XMP the bridge writes again renders the same
if want C23; then
  for X in 0004-masks/masks.xmp 0081-mask-groups/mask-groups.xmp 0090-mask-combine/mask-combine.xmp \
           0144-masks-combine-sum/masks-combine-sum.xmp; do
    N=$(dirname "$X"); D="$OUT/C23-$N"; mkdir -p "$D"
    if [ ! -f "$TESTS/$X" ]; then fail C23 "$N" "$X missing (fetch it from darktable-tests)"; continue; fi
    if "$DTB" "$OUT/C23-work" masks_desktop "$TESTS/images/mire1.cr2" "$TESTS/$X" "$D" > "$D/C23.log" 2>&1; then
      pass C23 "$N" "$(grep '^RESULT' "$D/C23.log" | grep -v 'RESULT engine\|RESULT exit' | cut -d' ' -f3- | tr '\n' ';')"
      cli "$TESTS/images/mire1.cr2" "$TESTS/$X" "$D/desktop_cli.png" "$D/cli.log"
      cmp_rec C23 "$N" "$D/desktop_masks_bridge.ppm" "$D/desktop_cli.png"
      cli "$TESTS/images/mire1.cr2" "$D/desktop_masks.xmp" "$D/bridge_xmp_cli.png" "$D/cli.log"
      cmp_rec C23 "$N/bridge-xmp" "$D/desktop_masks_bridge.ppm" "$D/bridge_xmp_cli.png"
    else
      fail C23 "$N" "$(grep '^FAIL' "$D/C23.log" | head -3 | tr '\n' ';') see $D/C23.log"
    fi
  done
fi

# C30: a data.db.lock left behind by a process Android ended. Its pid now
# belongs to another live process; darktable takes over the lock only when
# the pid is dead or (Linux) its command line lacks "darktable", so the
# foreign process is named darktable-stale here (on Android, /proc hides
# other apps and kill() says EPERM: the same verdict "alive"). The bridge
# removes the stale lock and the engine starts; an empty lock likewise.
if want C30; then
  D="$OUT/C30"; W30="$OUT/C30-work"; mkdir -p "$D" "$W30/config"
  X30="$TESTS/0001-exposure/exposure.xmp"
  "$DTB" "$W30" check "$X30" > "$D/first.log" 2>&1   # creates data.db
  bash -c 'exec -a darktable-stale sleep 60' & SP=$!
  sleep 0.3
  printf '%s\0' "$SP" > "$W30/config/data.db.lock"
  if "$DTB" "$W30" check "$X30" > "$D/stale-pid.log" 2>&1 && [ ! -f "$W30/config/data.db.lock" ]; then
    pass C30 live-pid "stale lock with a reused live pid ($SP) removed, engine started"
  else
    fail C30 live-pid "engine did not start over a stale lock: $(grep -m1 'FAIL\|dt_init' "$D/stale-pid.log") see $D/stale-pid.log"
  fi
  kill "$SP" 2>/dev/null
  : > "$W30/config/data.db.lock"
  if "$DTB" "$W30" check "$X30" > "$D/empty.log" 2>&1; then
    pass C30 empty "empty lock removed, engine started"
  else
    fail C30 empty "engine did not start over an empty lock, see $D/empty.log"
  fi
fi

# C58 (brief P8c): photos with an EXIF orientation. A JPEG made here (orientation 6 and 8) and copies of the
# test CR2 with its IFD0 orientation tag set (6 and 8; the test RAW itself has 0, read as "no rotation" by
# darktable, and the public test set has no portrait RAW). Opened without an XMP (the default edit), with the
# desktop test XMP (its flip entry is "auto") and with that XMP minus its flip entry: the bridge's render must
# be portrait and equal darktable-cli's; the bridge's export must be portrait with orientation tag 1 (or
# none); the XMP the bridge writes after a change must render the same in darktable-cli (desktop).
if want C58; then
  D58="$OUT/C58"; W58="$OUT/C58-work"; F58="$D58/fixtures"; mkdir -p "$F58"
  FX="python3 -I $HERE/../../tools/p8c-orient-fixtures.py"
  X58="$TESTS/0001-exposure/exposure.xmp"
  if $FX jpeg "$F58/P8C_6.jpg" 6 && $FX jpeg "$F58/P8C_8.jpg" 8 \
     && $FX raw "$TESTS/images/mire1.cr2" "$F58/P8C_6.cr2" 6 && $FX raw "$TESTS/images/mire1.cr2" "$F58/P8C_8.cr2" 8 \
     && $FX noflip "$X58" "$F58/noflip.xmp" > "$D58/fixtures.log" 2>&1; then
    for case in "P8C_6.jpg|-|tr" "P8C_8.jpg|-|bl" "P8C_6.cr2|-|" "P8C_8.cr2|-|" \
                "P8C_6.cr2|$X58|" "P8C_8.cr2|$X58|" "P8C_6.cr2|$F58/noflip.xmp|" "P8C_8.cr2|$F58/noflip.xmp|"; do
      IFS='|' read -r f x corner <<EOF
$case
EOF
      xn=$( [ "$x" = - ] && echo default || basename "$x" .xmp )
      n="$f-$xn"; d="$D58/$n"; mkdir -p "$d"
      rm -f "$F58/$f.xmp"
      if ! "$DTB" "$W58" p8corient "$F58/$f" "$x" "$d" > "$d/C58.log" 2>&1; then
        fail C58 "$n" "$(grep '^FAIL' "$d/C58.log" | head -3 | tr '\n' ';') see $d/C58.log"; continue
      fi
      note "INFO C58 $n: $(grep '^RESULT \(info\|size\|preview\|edit\)' "$d/C58.log" | cut -d' ' -f2- | tr '\n' ';')"
      if r=$($FX check "$d/bridge.ppm" portrait $corner 2>&1); then pass C58 "$n" "bridge render upright: $r"
      else fail C58 "$n" "bridge render not upright: $r"; fi
      if r=$($FX check "$d/export.jpg" portrait $corner 2>&1); then pass C58 "$n/export" "upright, tag 1 or none: $r"
      else fail C58 "$n/export" "$r"; fi
      rm -f "$F58/$f.xmp"
      if [ "$x" = - ]; then rm -f "$d/cli.png"; "$CLI" "$F58/$f" "$d/cli.png" --core --disable-opencl \
           --configdir "$OUT/cli-config" --cachedir "$OUT/cli-cache" $CLI_LEVEL >> "$d/cli.log" 2>&1
      else cli "$F58/$f" "$x" "$d/cli.png" "$d/cli.log"; fi
      cmp_rec C58 "$n/desktop" "$d/bridge.ppm" "$d/cli.png"
      rm -f "$F58/$f.xmp"
      cli "$F58/$f" "$d/edit.xmp" "$d/edit_cli.png" "$d/cli.log"
      cmp_rec C58 "$n/bridge-xmp" "$d/edit.ppm" "$d/edit_cli.png"
    done
  else
    fail C58 fixtures "tools/p8c-orient-fixtures.py failed: $(tail -2 "$D58/fixtures.log" | tr '\n' ';')"
  fi
fi

md5_after=$(cd "$TESTS" && md5sum images/mire1.cr2 images/xtransIV.raf images/hlrecovery.arw)
if [ "$md5_before" = "$md5_after" ]; then note "PASS safety: RAW files unchanged"
else note "FAIL safety: a RAW file changed"; fi

grep -q '^FAIL' "$SUMMARY" && exit 1
exit 0
