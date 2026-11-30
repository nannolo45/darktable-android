// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P8c, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p6i.c.
 *
 *   p8corient <raw> <xmp or -> <outdir>  C58: a photo with an EXIF
 *                                    orientation, opened with the given XMP
 *                                    (or "-": no XMP, the default edit as on
 *                                    import). Checks image_info's
 *                                    "orientation" (the file name ends in the
 *                                    EXIF orientation). Prints the image_info and
 *                                    render sizes and the preview pipe's
 *                                    size; writes the full render
 *                                    (bridge.ppm), a JPEG export
 *                                    (export.jpg), then changes exposure and
 *                                    writes the bridge's XMP (edit.xmp) and
 *                                    its render (edit.ppm). run_tests.sh
 *                                    compares everything with darktable-cli
 *                                    of the same file and XMP.
 */

static int cmd_p8corient(const char *raw, const char *xmp, const char *outdir)
{
  const char *x = strcmp(xmp, "-") ? xmp : NULL;
  MUST(dtb_open(raw, x));
  JsonNode *ii = get_json(dtb_image_info);
  JsonObject *im = json_node_get_object(ii);
  int w = 0, h = 0;
  MUST(dtb_render_size(1.0f, &w, &h));
  const long orient = json_object_has_member(im, "orientation") ? (long)json_object_get_int_member(im, "orientation") : -9;
  fprintf(stdout, "RESULT info %ldx%ld raw %ldx%ld orientation %ld\n",
          (long)json_object_get_int_member(im, "width"), (long)json_object_get_int_member(im, "height"),
          (long)json_object_get_int_member(im, "raw_width"), (long)json_object_get_int_member(im, "raw_height"), orient);
  // the fixtures' names end in their EXIF orientation: 6 is darktable's
  // ORIENTATION_ROTATE_CW_90_DEG (5), 8 its ORIENTATION_ROTATE_CCW_90_DEG (6)
  const char *dot = strrchr(raw, '.');
  const char tag = (dot && dot > raw) ? dot[-1] : '?';
  const long want = tag == '6' ? 5 : tag == '8' ? 6 : tag == '1' ? 0 : -9;
  CHECK(want == -9 || orient == want, "image_info orientation %ld, expected %ld for EXIF orientation %c", orient, want, tag);
  CHECK(json_object_get_int_member(im, "width") == w && json_object_get_int_member(im, "height") == h,
        "image_info size differs from render_size");
  json_node_unref(ii);
  fprintf(stdout, "RESULT size %dx%d\n", w, h);

  uint8_t *pv = NULL;
  int pw = 0, ph = 0;
  MUST(dtb_render_preview(512, &pv, &pw, &ph));
  fprintf(stdout, "RESULT preview %dx%d\n", pw, ph);
  CHECK((pw > ph) == (w > h), "preview pipe %dx%d and full pipe %dx%d disagree on the orientation", pw, ph, w, h);
  dtb_free(pv);

  int fw = 0, fh = 0;
  uint8_t *buf = render_full(&fw, &fh, NULL);
  write_ppm(path_join(outdir, "bridge.ppm"), buf, fw, fh);
  free(buf);
  MUST(dtb_export(path_join(outdir, "export.jpg"), "{\"format\":\"jpeg\",\"quality\":95,\"max_width\":1024,\"max_height\":1024}"));

  double ev = NAN;
  CHECK(module_info("exposure", 0, &ev, NULL, 0, NULL), "no exposure.0");
  char v[64];
  snprintf(v, sizeof(v), "%.9g", (isnan(ev) ? 0.0 : ev) + 0.5);
  MUST(dtb_param_set("exposure", 0, "exposure", v));
  MUST(dtb_xmp_write(path_join(outdir, "edit.xmp")));
  buf = render_full(&fw, &fh, NULL);
  write_ppm(path_join(outdir, "edit.ppm"), buf, fw, fh);
  fprintf(stdout, "RESULT edit %dx%d\n", fw, fh);
  free(buf);
  MUST(dtb_close());
  return g_fail;
}
