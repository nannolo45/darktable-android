// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of the 5.8 parity work (gap list), part of the test driver: dtb_test.c includes this file after
 * dtb_test_aitab.c.
 *
 *   x10harmony <raw> <xmp> <outdir>  C90: colour harmonizer's vectorscope link: from_vectorscope sets the rule and
 *              the anchor hue from a guide (one history item), to_vectorscope reads the same guide back (rotation
 *              within a degree, through the module's own RYB tables), no history; refusals (no rule, rotation out of
 *              range, missing arguments) change nothing.
 */

static int x10h_guide(int *type, int *rot)
{
  char *s = NULL;
  const int r = dtb_module_action("colorharmonizer", 0, "to_vectorscope", "{}", &s);
  if(r) return r;
  JsonNode *n = jparse_owned(s);
  JsonObject *o = json_node_get_object(n);
  *type = (int)json_object_get_int_member(o, "harmony");
  *rot = (int)json_object_get_int_member(o, "rotation");
  json_node_unref(n);
  return DTB_OK;
}

static int cmd_x10harmony(const char *raw, const char *xmp, const char *outdir)
{
  (void)outdir;
  MUST(dtb_open(raw, xmp));
  int end = 0;
  MUST(dtb_history_seal());
  const int h0 = history_count(&end);
  char *s = NULL;
  EXPECT(dtb_module_action("colorharmonizer", 0, "from_vectorscope", "{\"harmony\": 0, \"rotation\": 10}", &s), DTB_E_RANGE);
  EXPECT(dtb_module_action("colorharmonizer", 0, "from_vectorscope", "{\"harmony\": 7, \"rotation\": 360}", &s), DTB_E_RANGE);
  EXPECT(dtb_module_action("colorharmonizer", 0, "from_vectorscope", "{\"harmony\": 7}", &s), DTB_E_ARG);
  CHECK(history_count(&end) == h0, "a refused import wrote history");
  int worst = 0, n = 0;
  static const int cases[][2] = { { 7, 120 }, { 4, 0 }, { 1, 300 }, { 9, 45 } };
  for(int i = 0; i < 4; i++)
  {
    gchar *args = g_strdup_printf("{\"harmony\": %d, \"rotation\": %d}", cases[i][0], cases[i][1]);
    MUST(dtb_module_action("colorharmonizer", 0, "from_vectorscope", args, &s));
    g_free(args);
    MUST(dtb_history_seal());
    int type = -1, rot = -1;
    MUST(x10h_guide(&type, &rot));
    int d = abs(rot - cases[i][1]);
    d = MIN(d, 360 - d);
    worst = MAX(worst, d);
    fprintf(stdout, "RESULT harmony %d rotation %d -> read back %d rotation %d\n", cases[i][0], cases[i][1], type, rot);
    CHECK(type == cases[i][0], "harmony %d read back as %d", cases[i][0], type);
    n++;
  }
  CHECK(worst <= 1, "rotation read back off by %d degrees", worst);
  const int h1 = history_count(&end);
  CHECK(h1 > h0, "the imports wrote no history");
  int type = 0, rot = 0;
  MUST(x10h_guide(&type, &rot));
  CHECK(history_count(&end) == h1, "to_vectorscope wrote history");
  fprintf(stdout, "RESULT %d imports, worst rotation round trip %d degrees, history %d -> %d\n", n, worst, h0, h1);
  MUST(dtb_close());
  return g_fail;
}
