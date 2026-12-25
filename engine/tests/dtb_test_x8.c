// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief X8 (preferences), part of the test driver: dtb_test.c
 * includes this file after dtb_test_p11e.c.
 *
 *   x8conf <raw> <xmp> <outdir>  C82: dtb_conf_set / dtb_conf_get, the
 *                                whitelisted darktablerc keys of desktop's
 *                                preferences: refusals (unknown key, NULL,
 *                                misspelt choice, bad boolean) change
 *                                nothing; every key set and read back;
 *                                pixel interpolator (scaling) bilinear vs
 *                                lanczos3 changes a scaled render of the open
 *                                image and coming back gives the first render
 *                                again; compress_xmp_tags never / always
 *                                decides whether the XMP's params are "gz"
 *                                packed; omit_tag_hierarchy decides whether
 *                                the parents of a hierarchical tag are in the
 *                                XMP's simple tag list
 */

static gchar *x8_get(const char *key)
{
  char *v = NULL;
  if(dtb_conf_get(key, &v) != DTB_OK) return g_strdup("(error)");
  gchar *r = g_strdup(v);
  dtb_free(v);
  return r;
}

static int x8_count(const char *text, const char *needle)
{
  int n = 0;
  for(const char *p = text; p && (p = strstr(p, needle)); p += strlen(needle)) n++;
  return n;
}

/* the whole image at [scale] */
static uint8_t *x8_render(float scale, int *w, int *h)
{
  MUST(dtb_render_size(scale, w, h));
  uint8_t *buf = malloc((size_t)4 * *w * *h);
  MUST(dtb_render_region(0, 0, *w, *h, scale, buf));
  return buf;
}

static int cmd_x8conf(const char *raw, const char *xmp, const char *outdir)
{
  const char *scal = "plugins/lighttable/export/pixel_interpolator";
  // 1. refusals change nothing
  MUST(dtb_conf_set(scal, "lanczos3"));
  CHECK(dtb_conf_set("write_sidecar_files", "on import") == DTB_E_ARG, "a key outside the list was taken");
  CHECK(dtb_conf_set(NULL, "x") == DTB_E_ARG, "a NULL key was taken");
  CHECK(dtb_conf_set(scal, NULL) == DTB_E_ARG, "a NULL value was taken");
  CHECK(dtb_conf_set(scal, "Lanczos3") == DTB_E_ARG, "a misspelt choice was taken");
  CHECK(dtb_conf_set("plugins/lighttable/export/pixel_interpolator_warp", "lanczos3") == DTB_E_ARG,
        "lanczos3 was taken for the warp interpolator (desktop does not offer it)");
  CHECK(dtb_conf_set("omit_tag_hierarchy", "yes") == DTB_E_ARG, "\"yes\" was taken as a boolean");
  {
    char *v = NULL;
    CHECK(dtb_conf_get("opencl", &v) == DTB_E_ARG, "a key outside the list was read");
    gchar *s = x8_get(scal);
    CHECK(!strcmp(s, "lanczos3"), "a refusal changed the value: %s", s);
    g_free(s);
  }

  // 2. every key set and read back
  {
    static const char *const kv[][3] = {
      { "plugins/lighttable/export/pixel_interpolator_warp", "bilinear", "bilinear" },
      { "plugins/lighttable/export/pixel_interpolator_warp", "lanczos2", "lanczos2" },
      { "plugins/lighttable/export/pixel_interpolator_warp", "bicubic", "bicubic" },
      { "plugins/lighttable/export/pixel_interpolator", "bicubic", "bicubic" },
      { "plugins/lighttable/export/force_lcms2", "TRUE", "true" },
      { "plugins/lighttable/export/force_lcms2", "false", "false" },
      { "plugins/darkroom/basecurve/auto_apply_percamera_presets", "true", "true" },
      { "plugins/darkroom/basecurve/auto_apply_percamera_presets", "false", "false" },
      { "ui/detect_mono_exif", "true", "true" },
      { "ui/detect_mono_exif", "false", "false" },
      { "darkroom/ui/auto_module_name_update", "false", "false" },
      { "darkroom/ui/auto_module_name_update", "true", "true" },
      { "plugins/darkroom/ashift/autocrop_value", "2", "2" },
      { "plugins/darkroom/ashift/autocrop_value", "0", "0" },
      { "plugins/darkroom/ashift/autocrop_value", "1", "1" },
      { "compress_xmp_tags", "always", "always" },
      { "compress_xmp_tags", "only large entries", "only large entries" },
      { "omit_tag_hierarchy", "true", "true" },
      { "omit_tag_hierarchy", "false", "false" },
    };
    int ok = 0;
    for(size_t i = 0; i < G_N_ELEMENTS(kv); i++)
    {
      MUST(dtb_conf_set(kv[i][0], kv[i][1]));
      gchar *s = x8_get(kv[i][0]);
      CHECK(!strcmp(s, kv[i][2]), "%s set to %s reads %s", kv[i][0], kv[i][1], s);
      ok += !strcmp(s, kv[i][2]);
      g_free(s);
    }
    fprintf(stdout, "RESULT read back %d/%d\n", ok, (int)G_N_ELEMENTS(kv));
  }

  // 3. pixel interpolator (scaling) changes a scaled render of the open image
  MUST(dtb_open(raw, xmp));
  {
    int w1, h1, w2, h2, w3, h3, maxd = 0, maxb = 0;
    double meand = 0, meanb = 0;
    MUST(dtb_conf_set(scal, "bilinear"));
    uint8_t *a = x8_render(0.23f, &w1, &h1);
    MUST(dtb_conf_set(scal, "lanczos3"));
    uint8_t *b = x8_render(0.23f, &w2, &h2);
    MUST(dtb_conf_set(scal, "bilinear"));
    uint8_t *c = x8_render(0.23f, &w3, &h3);
    CHECK(w1 == w2 && h1 == h2 && w1 == w3 && h1 == h3, "sizes differ: %dx%d %dx%d %dx%d", w1, h1, w2, h2, w3, h3);
    if(w1 == w2 && h1 == h2 && w1 == w3 && h1 == h3)
    {
      diff_stats(a, b, (size_t)w1 * h1, &maxd, &meand);
      diff_stats(a, c, (size_t)w1 * h1, &maxb, &meanb);
      fprintf(stdout, "RESULT bilinear vs lanczos3 at 0.23: max %d mean %.4f; bilinear again: max %d mean %.4f (%dx%d)\n",
              maxd, meand, maxb, meanb, w1, h1);
      CHECK(maxd > 0 && meand > 0.01, "the scaling interpolator did not change the render (max %d mean %.4f)", maxd, meand);
      CHECK(maxb == 0, "bilinear again differs from the first bilinear render (max %d)", maxb);
      write_ppm(path_join(outdir, "x8_bilinear.ppm"), a, w1, h1);
      write_ppm(path_join(outdir, "x8_lanczos3.ppm"), b, w2, h2);
    }
    free(a); free(b); free(c);
    MUST(dtb_conf_set(scal, "lanczos3"));
  }

  // 4. compress_xmp_tags: never / always
  {
    char *never = path_join(outdir, "x8_never.xmp"), *always = path_join(outdir, "x8_always.xmp");
    MUST(dtb_conf_set("compress_xmp_tags", "never"));
    MUST(dtb_xmp_write(never));
    MUST(dtb_conf_set("compress_xmp_tags", "always"));
    MUST(dtb_xmp_write(always));
    gchar *tn = NULL, *ta = NULL;
    g_file_get_contents(never, &tn, NULL, NULL);
    g_file_get_contents(always, &ta, NULL, NULL);
    const int pn = x8_count(tn, "darktable:params=\""), gn = x8_count(tn, "darktable:params=\"gz");
    const int pa = x8_count(ta, "darktable:params=\""), ga = x8_count(ta, "darktable:params=\"gz");
    fprintf(stdout, "RESULT compress never: %d/%d params gz; always: %d/%d\n", gn, pn, ga, pa);
    CHECK(pn > 0 && gn == 0, "never: %d of %d params packed", gn, pn);
    CHECK(pa > 0 && ga == pa, "always: %d of %d params packed", ga, pa);
    g_free(tn); g_free(ta);
    MUST(dtb_conf_set("compress_xmp_tags", "only large entries"));
  }
  MUST(dtb_close());

  // 5. omit_tag_hierarchy: the simple tag list (dc:subject) with or without the parents
  {
    char *full = path_join(outdir, "x8_tags_full.xmp"), *leaf = path_join(outdir, "x8_tags_leaf.xmp");
    g_unlink(full); g_unlink(leaf);
    MUST(dtb_conf_set("omit_tag_hierarchy", "false"));
    MUST(dtb_metadata_set(raw, full, "{\"tags\": [\"x8parent|x8leaf\"]}"));
    MUST(dtb_conf_set("omit_tag_hierarchy", "true"));
    MUST(dtb_metadata_set(raw, leaf, "{\"tags\": [\"x8parent|x8leaf\"]}"));
    MUST(dtb_conf_set("omit_tag_hierarchy", "false"));
    gchar *tf = NULL, *tl = NULL;
    g_file_get_contents(full, &tf, NULL, NULL);
    g_file_get_contents(leaf, &tl, NULL, NULL);
    const int fp = x8_count(tf, "<rdf:li>x8parent</rdf:li>"), fl = x8_count(tf, "<rdf:li>x8leaf</rdf:li>");
    const int lp = x8_count(tl, "<rdf:li>x8parent</rdf:li>"), ll = x8_count(tl, "<rdf:li>x8leaf</rdf:li>");
    fprintf(stdout, "RESULT omit hierarchy off: parent %d leaf %d; on: parent %d leaf %d\n", fp, fl, lp, ll);
    CHECK(fp == 1 && fl == 1, "off: the simple list should hold parent and leaf (%d, %d)", fp, fl);
    CHECK(lp == 0 && ll == 1, "on: the simple list should hold only the leaf (%d, %d)", lp, ll);
    CHECK(x8_count(tl, "x8parent|x8leaf") >= 1, "on: the hierarchical tag went missing");
    g_free(tf); g_free(tl);
  }
  return g_fail;
}
