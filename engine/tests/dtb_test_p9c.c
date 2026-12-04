// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P9c, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p8a.c.
 *
 *   p9cgraphs <raw> <xmp> <outdir>  C61: the graph actions of P9c: tone
 *                                   equalizer's mask_histogram (256 bins,
 *                                   the counts add up to the pixels, the
 *                                   deciles ordered, nothing written; a
 *                                   module that is off answers ARG), its
 *                                   "auto" exposure and contrast (a module
 *                                   that is off: switched on, one item,
 *                                   nothing else; on: one item each, the
 *                                   value read back, the deciles moved
 *                                   towards desktop's targets), saturation
 *                                   curve's and colour zones' histograms
 *                                   (counts add up, nothing written)
 */

static double p9c_num(JsonObject *o, const char *k)
{
  return o && json_object_has_member(o, k) ? json_object_get_double_member(o, k) : NAN;
}

static gint64 p9c_sum(JsonArray *a)
{
  gint64 s = 0;
  for(guint i = 0; a && i < json_array_get_length(a); i++) s += json_array_get_int_element(a, i);
  return s;
}

static int cmd_p9cgraphs(const char *raw, const char *xmp, const char *outdir)
{
  (void)outdir;
  MUST(dtb_open(raw, xmp));

  // tone equalizer off: no mask to show
  MUST(dtb_set_enabled("toneequal", 0, 0));
  MUST(dtb_history_seal());
  JsonNode *off = action("toneequal", 0, "mask_histogram", "{}", DTB_E_ARG);
  if(off) json_node_unref(off);

  // auto on a module that is off: switched on, one item, the boosts unchanged
  const double e0 = param_num("toneequal", 0, "exposure_boost");
  int before = history_count(NULL);
  JsonNode *sw = action("toneequal", 0, "auto", "{\"which\": \"exposure\"}", DTB_OK);
  MUST(dtb_history_seal());
  CHECK(history_count(NULL) == before + 1, "auto on a module that is off: %d items after %d", history_count(NULL), before);
  CHECK(fabs(param_num("toneequal", 0, "exposure_boost") - e0) < 1e-9, "auto on a module that is off changed the exposure boost");
  CHECK(sw && json_object_get_boolean_member(json_node_get_object(sw), "switched_on"), "auto did not say it switched the module on");
  if(sw) json_node_unref(sw);

  // the mask histogram: nothing written
  before = history_count(NULL);
  JsonNode *hn = action("toneequal", 0, "mask_histogram", "{}", DTB_OK);
  JsonObject *h = hn ? json_node_get_object(hn) : NULL;
  JsonArray *counts = h ? json_object_get_array_member(h, "counts") : NULL;
  const gint64 sum = p9c_sum(counts);
  const gint64 px = h ? json_object_get_int_member(h, "pixels") : -1;
  const double fd = p9c_num(h, "first_decile"), ld = p9c_num(h, "last_decile");
  fprintf(stdout, "RESULT toneequal mask histogram: %u bins, %" G_GINT64_FORMAT " of %" G_GINT64_FORMAT " pixels counted, deciles %.3f .. %.3f EV\n",
          counts ? json_array_get_length(counts) : 0, sum, px, fd, ld);
  CHECK(counts && json_array_get_length(counts) == 256, "mask histogram: not 256 bins");
  CHECK(sum == px && px > 0, "mask histogram: counts add up to %" G_GINT64_FORMAT ", %" G_GINT64_FORMAT " pixels", sum, px);
  CHECK(isfinite(fd) && isfinite(ld) && fd <= ld && fd >= -10.0 && ld <= 6.0, "mask histogram deciles %g .. %g", fd, ld);
  CHECK(history_count(NULL) == before, "mask_histogram added a history item");
  if(hn) json_node_unref(hn);

  // auto exposure then auto contrast: one item each, the values read back
  JsonNode *ae = action("toneequal", 0, "auto", "{\"which\": \"exposure\"}", DTB_OK);
  MUST(dtb_history_seal());
  CHECK(history_count(NULL) == before + 1, "auto exposure: %d items after %d", history_count(NULL), before);
  const double e1 = param_num("toneequal", 0, "exposure_boost");
  JsonObject *aev = ae ? json_object_get_object_member(json_node_get_object(ae), "values") : NULL;
  CHECK(aev && fabs(p9c_num(aev, "exposure_boost") - e1) < 1e-5, "auto exposure answered %g, reads %g", p9c_num(aev, "exposure_boost"), e1);
  if(ae) json_node_unref(ae);
  JsonNode *ac = action("toneequal", 0, "auto", "{\"which\": \"contrast\"}", DTB_OK);
  MUST(dtb_history_seal());
  CHECK(history_count(NULL) == before + 2, "auto contrast: %d items after %d", history_count(NULL), before);
  const double c1 = param_num("toneequal", 0, "contrast_boost");
  if(ac) json_node_unref(ac);
  JsonNode *h2n = action("toneequal", 0, "mask_histogram", "{}", DTB_OK);
  JsonObject *h2 = h2n ? json_node_get_object(h2n) : NULL;
  const double fd2 = p9c_num(h2, "first_decile"), ld2 = p9c_num(h2, "last_decile");
  fprintf(stdout, "RESULT toneequal auto: exposure boost %.3f EV, contrast boost %.3f EV; deciles %.3f .. %.3f EV (desktop aims at about -7 .. -1)\n",
          e1, c1, fd2, ld2);
  CHECK(isfinite(e1) && isfinite(c1), "auto gave %g, %g", e1, c1);
  // the middle of the deciles nearer -4 EV than before (desktop centres the distribution on the nodes)
  CHECK(fabs((fd2 + ld2) / 2 + 4.0) <= fabs((fd + ld) / 2 + 4.0) + 0.5, "auto moved the mask's middle from %g to %g", (fd + ld) / 2, (fd2 + ld2) / 2);
  if(h2n) json_node_unref(h2n);
  JsonNode *bad = action("toneequal", 0, "auto", "{\"which\": \"brightness\"}", DTB_E_ARG);
  if(bad) json_node_unref(bad);

  // saturation curve's histogram
  MUST(dtb_set_enabled("satcurvergb", 0, 1));
  MUST(dtb_history_seal());
  before = history_count(NULL);
  JsonNode *sn = action("satcurvergb", 0, "histogram", "{}", DTB_OK);
  JsonObject *so = sn ? json_node_get_object(sn) : NULL;
  JsonArray *sc = so ? json_object_get_array_member(so, "counts") : NULL;
  const gint64 ssum = p9c_sum(sc), spx = so ? json_object_get_int_member(so, "pixels") : -1;
  fprintf(stdout, "RESULT satcurvergb histogram: %u bins, %" G_GINT64_FORMAT " of %" G_GINT64_FORMAT " pixels\n", sc ? json_array_get_length(sc) : 0, ssum, spx);
  CHECK(sc && json_array_get_length(sc) == 256 && ssum == spx && spx > 0, "saturation histogram: counts %" G_GINT64_FORMAT ", pixels %" G_GINT64_FORMAT, ssum, spx);
  CHECK(history_count(NULL) == before, "the saturation histogram added a history item");
  if(sn) json_node_unref(sn);

  // colour zones' histogram (LCh, four channels)
  MUST(dtb_set_enabled("colorzones", 0, 1));
  MUST(dtb_history_seal());
  before = history_count(NULL);
  JsonNode *zn = action("colorzones", 0, "histogram", "{}", DTB_OK);
  JsonObject *zo = zn ? json_node_get_object(zn) : NULL;
  JsonArray *zc = zo ? json_object_get_array_member(zo, "counts") : NULL;
  JsonArray *z0 = zc && json_array_get_length(zc) == 4 ? json_array_get_array_element(zc, 0) : NULL;
  const gint64 zsum = p9c_sum(z0), zpx = zo ? json_object_get_int_member(zo, "pixels") : -1;
  fprintf(stdout, "RESULT colorzones histogram: %s, %u bins, L counts %" G_GINT64_FORMAT " of %" G_GINT64_FORMAT " pixels\n",
          zo ? json_object_get_string_member(zo, "colorspace") : "?", z0 ? json_array_get_length(z0) : 0, zsum, zpx);
  CHECK(z0 && json_array_get_length(z0) == 256 && zsum == zpx && zpx > 0, "colour zones histogram: counts %" G_GINT64_FORMAT ", pixels %" G_GINT64_FORMAT, zsum, zpx);
  CHECK(zo && !strcmp(json_object_get_string_member(zo, "colorspace"), "LCh"), "colour zones histogram not in LCh");
  CHECK(history_count(NULL) == before, "the colour zones histogram added a history item");
  if(zn) json_node_unref(zn);
  MUST(dtb_close());
  return g_fail;
}
