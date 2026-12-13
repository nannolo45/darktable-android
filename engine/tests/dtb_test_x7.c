// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief X7 (masks and module gaps), part of the test driver:
 * dtb_test.c includes this file after dtb_test_p3d.c (it uses the driver's
 * helpers and p3d_add / p3d_root / p3d_members).
 *
 *   x7raster <raw> <xmp> <outdir>  C78: blend_get "raster_sources" (a mask
 *        that is off offers nothing; switched on it is offered to the
 *        instances after it, not usable for those before it); dtb_mask_add
 *        of a "raster" element (desktop's "add raster mask"): one history
 *        item, read back by dtb_masks with its source; the render follows the
 *        source's mask (inside the source's circle as with no mask, outside
 *        as with the instance off), inverted through the member's inverse;
 *        refusals (itself, a later instance, an id not offered, an unknown
 *        instance or field) change nothing; undo / redo; the bridge's XMP
 *        opened again lists and renders the same. Blend fulcrum:
 *        "parameter_used" for the modes desktop shows the slider for, the
 *        fulcrum set back to 0 EV by a mode without it
 */

/* the mean of the RGB channels over a square patch (centre cx, cy as
 * fractions; half side r pixels) */
#include <lcms2.h>

static double x7_patch(const uint8_t *buf, const int w, const int h, const double cx, const double cy, const int r)
{
  const int x0 = (int)(cx * w), y0 = (int)(cy * h);
  double sum = 0.0;
  long n = 0;
  for(int y = MAX(0, y0 - r); y <= MIN(h - 1, y0 + r); y++)
    for(int x = MAX(0, x0 - r); x <= MIN(w - 1, x0 + r); x++)
      for(int c = 0; c < 3; c++)
      {
        sum += buf[4 * ((size_t)y * w + x) + c];
        n++;
      }
  return n ? sum / n : 0.0;
}

/* the raster source entry op/prio of blend_get(target) "raster_sources": -1
 * absent, 0 listed but not usable, 1 usable */
static int x7_offered(const char *target, const int tprio, const char *op, const int prio)
{
  JsonNode *k = NULL;
  JsonObject *b = blend_of(&k, target, tprio);
  int r = -1;
  JsonArray *a = json_object_has_member(b, "raster_sources") ? json_object_get_array_member(b, "raster_sources") : NULL;
  for(guint i = 0; a && i < json_array_get_length(a); i++)
  {
    JsonObject *e = json_array_get_object_element(a, i);
    if(!strcmp(json_object_get_string_member(e, "op"), op) && json_object_get_int_member(e, "priority") == prio)
      r = json_object_get_boolean_member(e, "usable") ? 1 : 0;
  }
  json_node_unref(k);
  return r;
}

static int cmd_x7raster(const char *raw, const char *xmp, const char *outdir)
{
  MUST(dtb_open(raw, xmp));
  int end = 0;
  char *s = NULL;
  MUST(dtb_param_set("exposure", 0, "exposure", "0.5"));
  MUST(dtb_history_seal());
  int np = 0;
  MUST(dtb_instance_new("exposure", 0, &np));
  MUST(dtb_param_set("exposure", np, "exposure", "-2.5"));
  MUST(dtb_history_seal());

  // 1. a mask that is off is offered to nobody
  const int off0 = x7_offered("exposure", np, "exposure", 0);
  fprintf(stdout, "RESULT exposure 0 with its mask off, offered to exposure %d: %d\n", np, off0);
  CHECK(off0 == -1, "a module whose mask is off is offered as a raster source (%d)", off0);
  EXPECT(dtb_mask_add("exposure", np, "{\"type\":\"raster\",\"geometry\":{\"source\":\"exposure\",\"priority\":0}}", &s),
         DTB_E_ARG);

  // 2. exposure 0 gets a circle: its mask is offered to the instance after it,
  // the instance's own mask (off) is not offered back
  const int circle = p3d_add("exposure", 0, "{\"type\":\"circle\",\"geometry\":{\"center\":[0.5,0.5],\"radius\":0.15,\"border\":0.02}}");
  const int on0 = x7_offered("exposure", np, "exposure", 0);
  const int back = x7_offered("exposure", 0, "exposure", np);
  fprintf(stdout, "RESULT circle %d in exposure 0: offered to exposure %d: %d; exposure %d offered to exposure 0: %d\n",
          circle, np, on0, np, back);
  // which instance comes first in the pipe decides who may read whom
  const char *first_note = on0 == 1 ? "exposure 0 first" : "the new instance first";
  fprintf(stdout, "RESULT pipe order: %s\n", first_note);
  CHECK(on0 == 1, "the base instance's mask is not usable by the new instance after it (%d)", on0);
  CHECK(back == -1, "an instance whose mask is off is listed (%d)", back);

  int w, h;
  // A: np with no mask (everywhere -2.5 EV); C: np switched off
  uint8_t *ra = render_full(&w, &h, NULL);
  MUST(dtb_set_enabled("exposure", np, 0));
  MUST(dtb_history_seal());
  int wc, hc;
  uint8_t *rc = render_full(&wc, &hc, NULL);
  MUST(dtb_set_enabled("exposure", np, 1));
  MUST(dtb_history_seal());

  // 3. the raster element: one history item, read back with its source
  const int h0 = history_count(&end);
  const int rid = p3d_add("exposure", np, "{\"type\":\"raster\",\"geometry\":{\"source\":\"exposure\",\"priority\":0}}");
  const int h1 = history_count(&end);
  CHECK(h1 == h0 + 1, "a raster element is one history item (%d -> %d)", h0, h1);
  MUST(dtb_masks(&s));
  JsonNode *all = jparse_owned(s);
  JsonObject *ro = mask_find(all, rid);
  JsonObject *rg = ro ? json_object_get_object_member(ro, "geometry") : NULL;
  fprintf(stdout, "RESULT raster element %d: type %s, name %s, source %s %d id %d, found %d\n", rid,
          ro ? json_object_get_string_member(ro, "type") : "?", ro ? json_object_get_string_member(ro, "name") : "?",
          rg && json_object_has_member(rg, "source") ? json_object_get_string_member(rg, "source") : "?",
          rg && json_object_has_member(rg, "priority") ? (int)json_object_get_int_member(rg, "priority") : -1,
          rg && json_object_has_member(rg, "id") ? (int)json_object_get_int_member(rg, "id") : -1,
          rg && json_object_has_member(rg, "source_found") ? json_object_get_boolean_member(rg, "source_found") : -1);
  CHECK(ro && !strcmp(json_object_get_string_member(ro, "type"), "raster") && rg
          && json_object_has_member(rg, "source") && !strcmp(json_object_get_string_member(rg, "source"), "exposure")
          && json_object_get_int_member(rg, "priority") == 0 && json_object_get_int_member(rg, "id") == 0
          && json_object_get_boolean_member(rg, "source_found"),
        "raster element read back");
  json_node_unref(all);
  const int root = p3d_root("exposure", np);
  int ids[16];
  const int nm = p3d_members(root, ids);
  CHECK(nm >= 1 && ids[nm - 1] == rid, "the raster element is in the instance's own group");
  {
    JsonNode *k = NULL;
    JsonObject *b = blend_of(&k, "exposure", np);
    fprintf(stdout, "RESULT exposure %d mask after the raster element: %s\n", np, json_object_get_string_member(b, "masks"));
    json_node_unref(k);
  }

  // B: the render follows the source's mask
  int wb, hb;
  uint8_t *rb = render_full(&wb, &hb, NULL);
  const gboolean same = w == wb && h == hb && w == wc && h == hc;
  const int r = MAX(2, MIN(w, h) / 100);
  const double a_in = x7_patch(ra, w, h, 0.5, 0.5, r), a_out = x7_patch(ra, w, h, 0.06, 0.06, r);
  const double b_in = x7_patch(rb, w, h, 0.5, 0.5, r), b_out = x7_patch(rb, w, h, 0.06, 0.06, r);
  const double c_in = x7_patch(rc, w, h, 0.5, 0.5, r), c_out = x7_patch(rc, w, h, 0.06, 0.06, r);
  fprintf(stdout, "RESULT patch means (centre / corner): no mask %.1f / %.1f, raster %.1f / %.1f, instance off %.1f / %.1f\n",
          a_in, a_out, b_in, b_out, c_in, c_out);
  CHECK(same, "render sizes differ");
  CHECK(fabs(b_in - a_in) < 3.0, "inside the source's circle the raster mask is not fully on (%.1f vs %.1f)", b_in, a_in);
  CHECK(fabs(b_out - c_out) < 3.0, "outside the source's circle the raster mask is not off (%.1f vs %.1f)", b_out, c_out);
  CHECK(fabs(c_in - a_in) > 10.0, "the instance makes too small a difference to test (%.1f vs %.1f)", c_in, a_in);
  save_render(outdir, "x7_raster");

  // 4. inverted through the member's inverse
  MUST(dtb_mask_member_update(root, rid, "{\"inverse\":true}"));
  int wd, hd;
  uint8_t *rd = render_full(&wd, &hd, NULL);
  const double d_in = x7_patch(rd, wd, hd, 0.5, 0.5, r), d_out = x7_patch(rd, wd, hd, 0.06, 0.06, r);
  fprintf(stdout, "RESULT inverted raster mask: centre %.1f (instance off %.1f), corner %.1f (no mask %.1f)\n", d_in, c_in, d_out, a_out);
  CHECK(fabs(d_in - c_in) < 3.0 && fabs(d_out - a_out) < 3.0, "the inverted raster mask is not the other way round");
  save_render(outdir, "x7_raster_inverted");
  free(rd);

  // 5. refusals change nothing
  const int h2 = history_count(&end);
  gchar *self = g_strdup_printf("{\"type\":\"raster\",\"geometry\":{\"source\":\"exposure\",\"priority\":%d}}", np);
  EXPECT(dtb_mask_add("exposure", np, self, &s), DTB_E_ARG);
  g_free(self);
  // np's mask is on now, so it is advertised; exposure 0 comes before it and may not read it
  gchar *later = g_strdup_printf("{\"type\":\"raster\",\"geometry\":{\"source\":\"exposure\",\"priority\":%d}}", np);
  const int lat = x7_offered("exposure", 0, "exposure", np);
  fprintf(stdout, "RESULT exposure %d (mask on) offered to exposure 0: %d\n", np, lat);
  CHECK(lat == 0, "a later instance's mask is listed as usable or not listed (%d)", lat);
  EXPECT(dtb_mask_add("exposure", 0, later, &s), DTB_E_ARG);
  g_free(later);
  EXPECT(dtb_mask_add("exposure", np, "{\"type\":\"raster\",\"geometry\":{\"source\":\"exposure\",\"priority\":0,\"id\":7}}", &s), DTB_E_ARG);
  EXPECT(dtb_mask_add("exposure", np, "{\"type\":\"raster\",\"geometry\":{\"source\":\"nosuchop\",\"priority\":0}}", &s), DTB_E_NOT_FOUND);
  EXPECT(dtb_mask_add("exposure", np, "{\"type\":\"raster\",\"geometry\":{\"source\":\"exposure\",\"colour\":1}}", &s), DTB_E_NOT_FOUND);
  EXPECT(dtb_mask_add("exposure", np, "{\"type\":\"raster\",\"geometry\":{\"source\":3}}", &s), DTB_E_TYPE);
  EXPECT(dtb_mask_add("exposure", np, "{\"type\":\"raster\",\"geometry\":{}}", &s), DTB_E_ARG);
  CHECK(history_count(&end) == h2, "a refused raster element changed the history");

  // 6. undo / redo
  MUST(dtb_undo());  // the inverse
  MUST(dtb_undo());  // the element
  MUST(dtb_masks(&s));
  all = jparse_owned(s);
  CHECK(mask_find(all, rid) == NULL || p3d_members(root, ids) < nm, "undo leaves the raster element in the mask");
  json_node_unref(all);
  MUST(dtb_redo());
  MUST(dtb_redo());
  CHECK(p3d_members(root, ids) == nm, "redo does not bring the raster element back");

  // 7. the bridge's XMP opened again lists and renders the same
  MUST(dtb_masks(&s));
  gchar *listed = g_strdup(s);
  dtb_free(s);
  int w0, hh0;
  uint8_t *r0 = render_full(&w0, &hh0, NULL);
  char *xp = path_join(outdir, "x7_raster_reopen.xmp");
  MUST(dtb_xmp_write(xp));
  MUST(dtb_close());
  MUST(dtb_open(raw, xp));
  s = NULL;
  MUST(dtb_masks(&s));
  CHECK(!strcmp(s, listed), "the masks after reopening the bridge's XMP differ");
  fprintf(stdout, "RESULT reopened from the bridge's XMP: masks %s\n", strcmp(s, listed) ? "DIFFER" : "equal");
  dtb_free(s);
  int w1, hh1;
  uint8_t *r1 = render_full(&w1, &hh1, NULL);
  double mean = 0.0;
  const int mr = (w1 == w0 && hh1 == hh0) ? max_diff(r0, r1, (size_t)4 * w0 * hh0, &mean) : 999;
  fprintf(stdout, "RESULT reopened render vs before: max %d\n", mr);
  CHECK(mr == 0, "render after reopening differs (max %d)", mr);
  free(r0);
  free(r1);
  free(xp);
  g_free(listed);

  // 8. blend fulcrum (desktop's _blendif_blend_parameter_enabled)
  {
    JsonNode *k = NULL;
    MUST(dtb_blend_set("exposure", np, "{\"colorspace\":\"rgb_scene\",\"mode\":\"multiply\",\"parameter\":1.5}"));
    JsonObject *b = blend_of(&k, "exposure", np);
    const gboolean used = json_object_get_boolean_member(b, "parameter_used");
    const double p1 = json_object_get_double_member(b, "parameter");
    json_node_unref(k);
    MUST(dtb_blend_set("exposure", np, "{\"mode\":\"normal\"}"));
    b = blend_of(&k, "exposure", np);
    const gboolean used2 = json_object_get_boolean_member(b, "parameter_used");
    const double p2 = json_object_get_double_member(b, "parameter");
    json_node_unref(k);
    MUST(dtb_blend_set("exposure", np, "{\"mode\":\"rgb_red\",\"parameter\":-2}"));
    b = blend_of(&k, "exposure", np);
    const gboolean used3 = json_object_get_boolean_member(b, "parameter_used");
    json_node_unref(k);
    MUST(dtb_blend_set("exposure", np, "{\"colorspace\":\"lab\",\"mode\":\"multiply\",\"parameter\":1.0}"));
    b = blend_of(&k, "exposure", np);
    const gboolean used4 = json_object_get_boolean_member(b, "parameter_used");
    const double p4 = json_object_get_double_member(b, "parameter");
    json_node_unref(k);
    MUST(dtb_history_seal());
    fprintf(stdout, "RESULT fulcrum: multiply (scene) used %d value %.2f; normal used %d value %.2f; rgb red used %d; "
            "multiply (Lab) used %d value %.2f\n", used, p1, used2, p2, used3, used4, p4);
    CHECK(used && fabs(p1 - 1.5) < 1e-6, "multiply in RGB scene takes the fulcrum");
    CHECK(!used2 && p2 == 0.0, "normal keeps a fulcrum");
    CHECK(used3, "RGB red channel takes no fulcrum");
    CHECK(!used4 && p4 == 0.0, "multiply in Lab takes a fulcrum");
    EXPECT(dtb_blend_set("exposure", np, "{\"parameter\":19}"), DTB_E_RANGE);
  }

  free(ra);
  free(rb);
  free(rc);
  MUST(dtb_close());
  return g_fail;
}

/* C79: AgX's "curve" module action (the graph desktop draws, agx.c
 * _agx_draw_curve): 201 points over 0..1, non-decreasing, inside 0..1, the
 * pivot on the curve, the EV range of the parameters; a higher contrast
 * makes the curve steeper at the pivot; nothing written */
static int x7_curve_points(char *json, double *ys, double *pivot, double *bev, double *wev)
{
  JsonNode *n = jparse_owned(json); // frees json
  JsonObject *o = json_node_get_object(n);
  JsonArray *a = json_object_get_array_member(o, "points");
  const int count = (int)json_array_get_length(a);
  for(int k = 0; k < count && k < 201; k++)
    ys[k] = json_array_get_double_element(json_array_get_array_element(a, k), 1);
  JsonArray *pv = json_object_get_array_member(o, "pivot");
  pivot[0] = json_array_get_double_element(pv, 0);
  pivot[1] = json_array_get_double_element(pv, 1);
  *bev = json_object_get_double_member(o, "black_relative_ev");
  *wev = json_object_get_double_member(o, "white_relative_ev");
  json_node_unref(n);
  return count;
}

static int cmd_x7curve(const char *raw, const char *xmp, const char *outdir)
{
  (void)outdir;
  MUST(dtb_open(raw, xmp));
  int end = 0;
  MUST(dtb_param_set("agx", 0, "curve_contrast_around_pivot", "2.0"));
  MUST(dtb_history_seal());
  const int h0 = history_count(&end);
  char *s = NULL;
  MUST(dtb_module_action("agx", 0, "curve", "{}", &s));
  double y1[201], pv1[2], bev, wev;
  const int n1 = x7_curve_points(s, y1, pv1, &bev, &wev);
  int mono = 1, inside = 1;
  for(int k = 0; k < n1 && k < 201; k++)
  {
    if(y1[k] < -1e-6 || y1[k] > 1.0 + 1e-6) inside = 0;
    if(k && y1[k] < y1[k - 1] - 1e-6) mono = 0;
  }
  const int ki = (int)lround(pv1[0] * 200.0);
  const double on = (ki >= 0 && ki <= 200) ? fabs(y1[ki] - pv1[1]) : 9.0;
  fprintf(stdout, "RESULT agx curve: %d points, non-decreasing %d, inside 0..1 %d, pivot (%.3f, %.3f) off the curve by %.4f, EV %.2f .. %.2f\n",
          n1, mono, inside, pv1[0], pv1[1], on, bev, wev);
  CHECK(n1 == 201, "the curve has %d points, not 201", n1);
  CHECK(mono && inside, "the curve is not non-decreasing inside 0..1");
  CHECK(on < 0.02, "the pivot is off the curve by %.4f", on);
  CHECK(bev < 0.0 && wev > 0.0, "the EV range %.2f .. %.2f", bev, wev);
  CHECK(history_count(&end) == h0, "the curve action wrote history");
  // a higher contrast: steeper at the pivot
  MUST(dtb_param_set("agx", 0, "curve_contrast_around_pivot", "4.0"));
  MUST(dtb_history_seal());
  MUST(dtb_module_action("agx", 0, "curve", "{}", &s));
  double y2[201], pv2[2];
  x7_curve_points(s, y2, pv2, &bev, &wev);
  const int a = MAX(0, ki - 5), b = MIN(200, ki + 5);
  const double s1 = y1[b] - y1[a], s2 = y2[b] - y2[a];
  fprintf(stdout, "RESULT agx contrast 2 -> 4: rise around the pivot %.4f -> %.4f\n", s1, s2);
  CHECK(s2 > s1, "a higher contrast did not make the curve steeper (%.4f -> %.4f)", s1, s2);
  MUST(dtb_close());
  return g_fail;
}

/* C80: the user's ICC files (colorin / colorout action user_profiles): files
 * put in <configdir>/color/in and /out are added to the profile lists
 * without a restart, as darktable adds them at start; a file that is no ICC
 * profile is listed with loaded false; a second call adds nothing; the file
 * appears in colorin's and colorout's list_profiles and can be chosen;
 * nothing is written to history by the listing */
static void x7_write_icc(const char *path, const char *desc)
{
  cmsHPROFILE p = cmsCreate_sRGBProfile();
  cmsMLU *mlu = cmsMLUalloc(NULL, 1);
  cmsMLUsetASCII(mlu, "en", "US", desc);
  cmsWriteTag(p, cmsSigProfileDescriptionTag, mlu);
  cmsMLUfree(mlu);
  cmsSaveProfileToFile(p, path);
  cmsCloseProfile(p);
}

static JsonObject *x7_file(JsonArray *files, const char *file, const char *kind)
{
  for(guint i = 0; i < json_array_get_length(files); i++)
  {
    JsonObject *o = json_array_get_object_element(files, i);
    if(!strcmp(json_object_get_string_member(o, "file"), file) && !strcmp(json_object_get_string_member(o, "kind"), kind)) return o;
  }
  return NULL;
}

static int x7_listed(JsonArray *a, const char *kind, const char *filename, int *current)
{
  int n = 0;
  for(guint i = 0; i < json_array_get_length(a); i++)
  {
    JsonObject *o = json_array_get_object_element(a, i);
    if(strcmp(json_object_get_string_member(o, "kind"), kind) || strcmp(json_object_get_string_member(o, "filename"), filename)) continue;
    n++;
    if(current) *current = json_object_get_boolean_member(o, "current");
  }
  return n;
}

static int cmd_x7icc(const char *raw, const char *xmp, const char *outdir)
{
  (void)outdir;
  MUST(dtb_open(raw, xmp));
  int end = 0;
  const int h0 = history_count(&end);
  JsonNode *u0 = action("colorin", 0, "user_profiles", NULL, DTB_OK);
  if(!u0) { MUST(dtb_close()); return 1; }
  gchar *fin = g_strdup(json_object_get_string_member(json_node_get_object(u0), "folder_in"));
  gchar *fout = g_strdup(json_object_get_string_member(json_node_get_object(u0), "folder_out"));
  json_node_unref(u0);
  gchar *pin = g_build_filename(fin, "x7-test-in.icc", NULL);
  gchar *pout = g_build_filename(fout, "x7-test-out.icc", NULL);
  gchar *pbad = g_build_filename(fin, "x7-not-a-profile.icc", NULL);
  x7_write_icc(pin, "X7 test input RGB");
  x7_write_icc(pout, "X7 test output RGB");
  g_file_set_contents(pbad, "this is not an ICC profile", -1, NULL);

  JsonNode *u1 = action("colorout", 0, "user_profiles", NULL, DTB_OK);
  JsonObject *o1 = u1 ? json_node_get_object(u1) : NULL;
  JsonArray *files = o1 ? json_object_get_array_member(o1, "files") : NULL;
  JsonObject *fi = files ? x7_file(files, "x7-test-in.icc", "input") : NULL;
  JsonObject *fo = files ? x7_file(files, "x7-test-out.icc", "output") : NULL;
  JsonObject *fb = files ? x7_file(files, "x7-not-a-profile.icc", "input") : NULL;
  const int added1 = o1 ? (int)json_object_get_int_member(o1, "added") : -1;
  fprintf(stdout, "RESULT user ICC files: %u listed, %d added; input %s (%s), output %s (%s, working %d), bad file loaded %d (%s)\n",
          files ? json_array_get_length(files) : 0, added1, fi && json_object_get_boolean_member(fi, "loaded") ? "loaded" : "NOT loaded",
          fi ? json_object_get_string_member(fi, "name") : "-", fo && json_object_get_boolean_member(fo, "loaded") ? "loaded" : "NOT loaded",
          fo ? json_object_get_string_member(fo, "name") : "-", fo ? json_object_get_boolean_member(fo, "working") : -1,
          fb ? json_object_get_boolean_member(fb, "loaded") : -1, fb ? json_object_get_string_member(fb, "reason") : "-");
  CHECK(fi && json_object_get_boolean_member(fi, "loaded"), "the input ICC file was not loaded");
  CHECK(fo && json_object_get_boolean_member(fo, "loaded"), "the output ICC file was not loaded");
  CHECK(fo && json_object_get_boolean_member(fo, "working"), "an sRGB matrix profile is a working profile too");
  CHECK(fi && !strcmp(json_object_get_string_member(fi, "name"), "X7 test input RGB"), "the profile's name is its description");
  CHECK(fb && !json_object_get_boolean_member(fb, "loaded") && json_object_get_string_member(fb, "reason")[0],
        "a file that is no ICC profile is listed as not loaded, with a reason");
  if(u1) json_node_unref(u1);

  JsonNode *u2 = action("colorin", 0, "user_profiles", NULL, DTB_OK);
  const int added2 = u2 ? (int)json_object_get_int_member(json_node_get_object(u2), "added") : -1;
  if(u2) json_node_unref(u2);
  fprintf(stdout, "RESULT second call: %d added\n", added2);
  CHECK(added2 == 0, "a second call added %d profiles", added2);

  JsonNode *li = action("colorin", 0, "list_profiles", NULL, DTB_OK);
  const int nin = li ? x7_listed(json_node_get_array(li), "input", pin, NULL) : 0;
  const int nwork = li ? x7_listed(json_node_get_array(li), "work", pout, NULL) : 0;
  if(li) json_node_unref(li);
  JsonNode *lo = action("colorout", 0, "list_profiles", NULL, DTB_OK);
  const int nout = lo ? x7_listed(json_node_get_array(lo), "output", pout, NULL) : 0;
  const guint out_entries = lo ? json_array_get_length(json_node_get_array(lo)) : 0;
  if(lo) json_node_unref(lo);
  fprintf(stdout, "RESULT lists: input %d, working %d, export %d (of %u export entries)\n", nin, nwork, nout, out_entries);
  CHECK(nin == 1, "colorin lists the input file %d times", nin);
  CHECK(nwork == 1, "colorin's working profiles list the output file %d times", nwork);
  CHECK(nout == 1, "colorout lists the output file %d times", nout);
  CHECK(history_count(&end) == h0, "listing profiles wrote history");

  // choosing it: colorout writes type and filename; the list marks it
  gchar *v = g_strdup_printf("{\"type\":\"DT_COLORSPACE_FILE\",\"filename\":\"%s\"}", pout);
  MUST(dtb_params_set("colorout", 0, v));
  g_free(v);
  MUST(dtb_history_seal());
  int cur = 0;
  JsonNode *lo2 = action("colorout", 0, "list_profiles", NULL, DTB_OK);
  if(lo2) { x7_listed(json_node_get_array(lo2), "output", pout, &cur); json_node_unref(lo2); }
  fprintf(stdout, "RESULT chosen: current %d, history %d -> %d\n", cur, h0, history_count(&end));
  CHECK(cur, "the chosen file is not the current export profile");
  CHECK(history_count(&end) == h0 + 1, "choosing the profile is one history item");
  unlink(pin); unlink(pout); unlink(pbad);
  g_free(pin); g_free(pout); g_free(pbad); g_free(fin); g_free(fout);
  MUST(dtb_close());
  return g_fail;
}
