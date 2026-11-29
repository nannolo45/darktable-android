// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P6h, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p6g.c.
 *
 *   p6hhistory <raw> <xmp> <outdir>  C50: one history item per action, as
 *                                    desktop: rgb levels and levels "auto",
 *                                    basic adjustments "auto", colour
 *                                    harmonizer "analyze" on a module that is
 *                                    off (the switch on and the change are
 *                                    one item and one undo step); an action
 *                                    inside the app's own history group is
 *                                    part of that group; graduated density's
 *                                    new line (desktop's right-button drag:
 *                                    both ends new) is one item; XMP per case
 *                                    (p6h_<case>.xmp) for darktable-cli.
 */

/* p6h_<name>.xmp and the bridge's render of the same state p6h_<name>_bridge.ppm, for the darktable-cli parity */
static void p6h_write(const char *outdir, const char *name)
{
  int w = 0, h = 0;
  uint8_t *px = render_full(&w, &h, NULL);
  gchar *f = g_strdup_printf("p6h_%s_bridge.ppm", name);
  write_ppm(path_join(outdir, f), px, w, h);
  g_free(f);
  free(px);
  f = g_strdup_printf("p6h_%s.xmp", name);
  MUST(dtb_xmp_write(path_join(outdir, f)));
  g_free(f);
}

static void p6h_off_case(const char *name, const char *op, const char *act, const char *args, const char *raw,
                         const char *xmp, const char *outdir)
{
  MUST(dtb_open(raw, xmp));
  int en = -1;
  module_info(op, 0, NULL, NULL, 0, &en);
  if(en) MUST(dtb_set_enabled(op, 0, 0));
  MUST(dtb_history_seal());
  const int before = history_count(NULL);
  JsonNode *r = action(op, 0, act, args, DTB_OK);
  if(r) json_node_unref(r);
  MUST(dtb_history_seal());
  const int after = history_count(NULL);
  en = -1;
  module_info(op, 0, NULL, NULL, 0, &en);
  CHECK(after == before + 1, "%s: module off, %d history items before, %d after (one expected, as desktop)", name, before,
        after);
  CHECK(en == 1, "%s: the action did not switch %s on", name, op);
  p6h_write(outdir, name);
  // one undo step back to the module off
  MUST(dtb_undo());
  const int undone = history_count(NULL);
  en = -1;
  module_info(op, 0, NULL, NULL, 0, &en);
  CHECK(undone == before && en == 0, "%s: one undo gives %d items (%d before), module %s", name, undone, before,
        en ? "on" : "off");
  fprintf(stdout, "RESULT %s: module off, history %d -> %d, one undo -> %d (module %s)\n", name, before, after, undone,
          en ? "on" : "off");
  MUST(dtb_close());
}

static int cmd_p6hhistory(const char *raw, const char *xmp, const char *outdir)
{
  // ---- item 1.1: one history item per action
  p6h_off_case("rgblevels_auto", "rgblevels", "auto_levels", "{}", raw, xmp, outdir);
  p6h_off_case("levels_auto", "levels", "auto", "{}", raw, xmp, outdir);
  p6h_off_case("basicadj_auto", "basicadj", "auto", "{}", raw, xmp, outdir);
  p6h_off_case("colorharmonizer_analyze", "colorharmonizer", "analyze", "{}", raw, xmp, outdir);
  // inside the app's own group: the action is part of it (one item for the group, nothing sealed by the action)
  {
    MUST(dtb_open(raw, xmp));
    MUST(dtb_set_enabled("levels", 0, 0));
    MUST(dtb_history_seal());
    const int before = history_count(NULL);
    MUST(dtb_history_group_begin());
    JsonNode *r = action("levels", 0, "auto", "{}", DTB_OK);
    if(r) json_node_unref(r);
    MUST(dtb_params_set("levels", 0, "{\"levels[0]\": 0.05}"));
    MUST(dtb_history_group_end(1));
    const int after = history_count(NULL);
    CHECK(after == before + 1, "group: %d items for an action and a change of the same module in one group", after - before);
    CHECK(fabs(param_num("levels", 0, "levels/0") - 0.05) < 1e-6, "group: the change after the action was lost");
    fprintf(stdout, "RESULT action in the app's group: history %d -> %d\n", before, after);
    MUST(dtb_close());
  }
  // ---- item 1.2: graduated density's new line: both ends where the finger was held and lifted
  {
    MUST(dtb_open(raw, xmp));
    MUST(dtb_set_enabled("graduatednd", 0, 1));
    MUST(dtb_params_set("graduatednd", 0, "{\"density\": 2.0}"));
    MUST(dtb_history_seal());
    const int before = history_count(NULL);
    JsonNode *r = action("graduatednd", 0, "set_line", "{\"line\": [0.3, 0.2, 0.7, 0.7]}", DTB_OK);
    MUST(dtb_history_seal());
    const int after = history_count(NULL);
    const double rot = param_num("graduatednd", 0, "rotation"), off = param_num("graduatednd", 0, "offset");
    CHECK(after == before + 1, "new line: %d items", after - before);
    CHECK(rot < -1.0, "new line falling to the right: rotation %g", rot);
    fprintf(stdout, "RESULT graduatednd new line 0.3,0.2 - 0.7,0.7: history %d -> %d, rotation %.4f offset %.4f\n",
            before, after, rot, off);
    if(r) json_node_unref(r);
    p6h_write(outdir, "graduatednd_newline");
    MUST(dtb_close());
  }
  return g_fail;
}
