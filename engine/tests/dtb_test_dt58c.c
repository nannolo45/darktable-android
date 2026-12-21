// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Test of brief DT58-composite, part of the test driver: dtb_test.c includes
 * this file (it uses the driver's helpers).
 *
 *   dt58composite <raw> <xmp> <outdir>  C92: composite (iop/overlay.c) with
 *        another photo as its overlay. A bright JPEG is exported from the
 *        test raw (exposure +3 EV) and becomes the overlay through
 *        module_action overlay set_image: one history item, "image" reads
 *        back its file and found; the preview gets brighter; the open photo
 *        itself refused; opacity 0 renders as without the overlay; at scale 30 %
 *        the top left alignment renders differently from the centre; clear
 *        empties it; undo brings the overlay back; the bridge's XMP opened
 *        again names the same file and renders the same
 */

static double dt58c_mean(void)
{
  uint8_t *px = NULL;
  int w = 0, h = 0;
  MUST(dtb_render_preview(384, &px, &w, &h));
  double sum = 0.0;
  for(size_t i = 0; i < (size_t)w * h; i++) sum += px[4 * i] + px[4 * i + 1] + px[4 * i + 2];
  dtb_free(px);
  return sum / (3.0 * w * h);
}

static int dt58c_hist_end(void)
{
  char *s = NULL;
  MUST(dtb_history(&s));
  JsonNode *n = json_from_string(s, NULL);
  const int end = (int)json_object_get_int_member(json_node_get_object(n), "end");
  json_node_unref(n);
  dtb_free(s);
  return end;
}

/* overlay "image": filename and found */
static gchar *dt58c_image(gboolean *found, int *imgid)
{
  char *s = NULL;
  MUST(dtb_module_action("overlay", 0, "image", "{}", &s));
  JsonNode *n = json_from_string(s, NULL);
  JsonObject *o = json_node_get_object(n);
  gchar *f = g_strdup(json_object_get_string_member(o, "filename"));
  *found = json_object_get_boolean_member(o, "found");
  *imgid = (int)json_object_get_int_member(o, "imgid");
  json_node_unref(n);
  dtb_free(s);
  return f;
}

static int cmd_dt58composite(const char *raw, const char *xmp, const char *outdir)
{
  // the overlay: the test raw, 3 EV brighter, as a JPEG
  char *ov = path_join(outdir, "dt58c_overlay.jpg");
  MUST(dtb_open(raw, xmp));
  MUST(dtb_param_set("exposure", 0, "exposure", "3.0"));
  MUST(dtb_history_seal());
  MUST(dtb_export(ov, "{\"format\":\"jpeg\",\"quality\":90,\"max_width\":800,\"max_height\":800}"));
  MUST(dtb_close());

  MUST(dtb_open(raw, xmp));
  const double plain = dt58c_mean();
  MUST(dtb_set_enabled("overlay", 0, 1));
  MUST(dtb_history_seal());
  const double empty = dt58c_mean();
  fprintf(stdout, "RESULT plain mean %.2f, composite on without an image %.2f\n", plain, empty);
  CHECK(fabs(empty - plain) < 1.0, "composite without an image changes the picture (%.2f vs %.2f)", empty, plain);

  // the photo itself is refused, nothing written
  const int e0 = dt58c_hist_end();
  char *s = NULL;
  gchar *args = g_strdup_printf("{\"path\": \"%s\"}", raw);
  EXPECT(dtb_module_action("overlay", 0, "set_image", args, &s), DTB_E_ARG);
  g_free(args);
  EXPECT(dtb_module_action("overlay", 0, "set_image", "{\"path\": \"/no/such/file.jpg\"}", &s), DTB_E_IO);
  EXPECT(dtb_module_action("overlay", 0, "set_image", "{}", &s), DTB_E_TYPE);
  CHECK(dt58c_hist_end() == e0, "a refused set_image wrote history");

  // set the overlay
  args = g_strdup_printf("{\"path\": \"%s\"}", ov);
  MUST(dtb_module_action("overlay", 0, "set_image", args, &s));
  fprintf(stdout, "RESULT set_image -> %s\n", s);
  dtb_free(s);
  MUST(dtb_history_seal());
  const int e1 = dt58c_hist_end();
  CHECK(e1 == e0 + 1, "set_image: history end %d, expected %d", e1, e0 + 1);
  gboolean found = FALSE;
  int id = 0;
  gchar *f = dt58c_image(&found, &id);
  gchar *canon = g_canonicalize_filename(ov, NULL);
  fprintf(stdout, "RESULT image: %s found %d imgid %d\n", f, found, id);
  CHECK(found && id > 0 && !strcmp(f, canon), "image reads back %s (found %d), expected %s", f, found, canon);
  g_free(f);
  const double with = dt58c_mean();
  fprintf(stdout, "RESULT mean with the bright overlay %.2f (plain %.2f)\n", with, plain);
  CHECK(with > plain + 10.0, "the overlay does not brighten the picture (%.2f vs %.2f)", with, plain);

  // the same photo again: nothing written
  MUST(dtb_module_action("overlay", 0, "set_image", args, &s));
  CHECK(strstr(s, "\"changed\": false") != NULL || strstr(s, "\"changed\":false") != NULL, "same image again: %s", s);
  dtb_free(s);
  MUST(dtb_history_seal());
  CHECK(dt58c_hist_end() == e1, "the same image again wrote history");

  // opacity 0 renders as without the overlay
  MUST(dtb_param_set("overlay", 0, "opacity", "0"));
  MUST(dtb_history_seal());
  const double transparent = dt58c_mean();
  fprintf(stdout, "RESULT opacity 0: mean %.2f\n", transparent);
  CHECK(fabs(transparent - plain) < 1.0, "opacity 0 is not the plain picture (%.2f vs %.2f)", transparent, plain);
  MUST(dtb_undo());
  // alignment and scale are plain parameters (the 9 buttons write alignment 0..8)
  MUST(dtb_param_set("overlay", 0, "scale", "30"));
  MUST(dtb_history_seal());
  const double centre = dt58c_mean();
  MUST(dtb_param_set("overlay", 0, "alignment", "0"));
  MUST(dtb_history_seal());
  const double corner = dt58c_mean();
  fprintf(stdout, "RESULT scale 30 %%: centre mean %.2f, top left %.2f\n", centre, corner);
  CHECK(centre < with - 1.0 && corner < with - 1.0, "a small overlay is not smaller (%.2f, %.2f vs %.2f)", centre, corner, with);
  CHECK(fabs(corner - centre) > 0.05, "alignment top left renders as centre (%.2f vs %.2f)", corner, centre);
  MUST(dtb_undo());
  MUST(dtb_undo());

  // XMP round trip
  char *x = path_join(outdir, "dt58c.xmp");
  MUST(dtb_xmp_write(x));
  MUST(dtb_close());
  MUST(dtb_open(raw, x));
  f = dt58c_image(&found, &id);
  const double again = dt58c_mean();
  fprintf(stdout, "RESULT reopened: %s found %d, mean %.2f\n", f, found, again);
  CHECK(found && !strcmp(f, canon), "reopened: %s found %d", f, found);
  CHECK(fabs(again - with) < 1.0, "reopened renders differently (%.2f vs %.2f)", again, with);
  g_free(f);

  // clear, then undo
  MUST(dtb_module_action("overlay", 0, "clear", "{}", &s));
  dtb_free(s);
  MUST(dtb_history_seal());
  f = dt58c_image(&found, &id);
  const double cleared = dt58c_mean();
  fprintf(stdout, "RESULT cleared: '%s' imgid %d mean %.2f\n", f, id, cleared);
  CHECK(!f[0] && id <= 0 && fabs(cleared - plain) < 1.0, "clear: '%s' imgid %d mean %.2f", f, id, cleared);
  g_free(f);
  MUST(dtb_undo());
  f = dt58c_image(&found, &id);
  CHECK(!strcmp(f, canon), "undo of clear: %s", f);
  g_free(f);
  MUST(dtb_close());

  g_free(canon);
  g_free(args);
  free(x);
  free(ov);
  return g_fail;
}
