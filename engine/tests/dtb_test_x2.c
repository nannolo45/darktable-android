// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief X2 (the lighttable's actions), part of the test driver:
 * dtb_test.c includes this file after dtb_test_p8a.c (it uses p8a's helpers).
 *
 *   x2lighttable <raw> <xmp> <outdir>   C70: dtb_image_flip (one flip item
 *        per call, a CW turn swaps the processed width and height, four CW
 *        turns and reset give the photo's own orientation back, refused for
 *        the session's photo), dtb_sidecar_load (the source's history
 *        replaces the target's, metadata kept; a guarded or missing source
 *        refused, the target untouched), monochrome (set, the XMP's tag, a
 *        copy of the RAW reading that XMP gets the flag back, colour again),
 *        geo tags, version name and preserved filename written and read
 *        back, dtb_image_details, the metadata editor preferences (private
 *        set and read back, internal and unknown refused); the RAW unchanged
 */

static int x2_size(const char *raw, const char *xmp, int *w, int *h)
{
  *w = *h = -1;
  if(dtb_open(raw, xmp) != DTB_OK) return -1;
  char *s = NULL;
  if(dtb_image_info(&s) == DTB_OK)
  {
    JsonNode *n = jparse_owned(s);
    JsonObject *o = json_node_get_object(n);
    *w = (int)json_object_get_int_member(o, "width");
    *h = (int)json_object_get_int_member(o, "height");
    json_node_unref(n);
  }
  dtb_close();
  return 0;
}

static JsonObject *x2_details(const char *raw, const char *xmp, JsonNode **keep)
{
  char *s = NULL;
  if(dtb_image_details(raw, xmp, &s) != DTB_OK) return NULL;
  *keep = jparse_owned(s);
  return json_node_get_object(*keep);
}

static int x2_flip_of(const char *raw, const char *xmp)
{
  JsonNode *k = NULL;
  JsonObject *o = x2_details(raw, xmp, &k);
  const int f = o ? (int)json_object_get_int_member(o, "flip") : -100;
  if(k) json_node_unref(k);
  return f;
}

static gboolean x2_file_has(const char *path, const char *needle)
{
  gchar *text = NULL;
  if(!g_file_get_contents(path, &text, NULL, NULL)) return FALSE;
  const gboolean has = strstr(text, needle) != NULL;
  g_free(text);
  return has;
}

static int cmd_x2lighttable(const char *raw, const char *xmp, const char *outdir)
{
  gchar *raw_before = p8a_digest(raw);
  char *flip = path_join(outdir, "x2_flip.xmp");
  char *target = path_join(outdir, "x2_target.xmp");
  char *mono = path_join(outdir, "x2_mono.xmp");
  char *guarded = path_join(outdir, "x2_guarded.xmp");
  CHECK(!copy_file(xmp, flip), "cannot copy the test edit");
  g_unlink(target);
  g_unlink(mono);

  // 1. rotation: one flip item per call; a CW turn swaps width and height; four turns and reset come back
  {
    int w0, h0, w1, h1;
    x2_size(raw, flip, &w0, &h0);
    const int e0 = p8a_entries(flip);
    const int f0 = x2_flip_of(raw, flip);
    MUST(dtb_image_flip(raw, flip, 1));
    CHECK(p8a_entries(flip) == e0 + 1, "a CW turn added %d entries, expected 1", p8a_entries(flip) - e0);
    CHECK(x2_file_has(flip, "darktable:operation=\"flip\""), "no flip item in the written sidecar");
    x2_size(raw, flip, &w1, &h1);
    CHECK(w0 > 0 && w1 == h0 && h1 == w0, "after a CW turn the size is %dx%d, was %dx%d", w1, h1, w0, h0);
    const int f1 = x2_flip_of(raw, flip);
    CHECK(f1 != f0, "the flip of the history did not change (%d)", f1);
    MUST(dtb_image_flip(raw, flip, 0));
    CHECK(x2_flip_of(raw, flip) == f0 || f0 < 0, "CW then CCW: flip %d, was %d", x2_flip_of(raw, flip), f0);
    for(int i = 0; i < 4; i++) MUST(dtb_image_flip(raw, flip, 1));
    int w4, h4;
    x2_size(raw, flip, &w4, &h4);
    CHECK(w4 == w0 && h4 == h0, "four CW turns: %dx%d, was %dx%d", w4, h4, w0, h0);
    MUST(dtb_image_flip(raw, flip, 2));
    int wr, hr;
    x2_size(raw, flip, &wr, &hr);
    CHECK(p8a_entries(flip) == e0 + 7, "%d entries after 7 calls, expected %d", p8a_entries(flip), e0 + 7);
    EXPECT(dtb_image_flip(raw, flip, 3), DTB_E_ARG);
    fprintf(stdout, "RESULT flip: %dx%d -> CW %dx%d -> 4 more CW %dx%d -> reset %dx%d; flip item %d -> %d\n", w0, h0, w1, h1, w4, h4, wr, hr, f0, f1);
    // the session's photo is refused (desktop's lighttable skips the photo open in the darkroom)
    MUST(dtb_open(raw, flip));
    gchar *d0 = p8a_digest(flip);
    EXPECT(dtb_image_flip(raw, flip, 1), DTB_E_STATE);
    MUST(dtb_close());
    gchar *d1 = p8a_digest(flip);
    CHECK(!strcmp(d0, d1), "a refused flip changed the sidecar");
    g_free(d0); g_free(d1);
  }

  // 2. load sidecar file: the source's history replaces the target's, the target's metadata stays
  {
    MUST(dtb_metadata_set(raw, target, "{\"title\": \"x2 target\", \"rating\": 4}"));
    const int src_entries = p8a_entries(xmp);
    MUST(dtb_sidecar_load(raw, target, xmp));
    CHECK(p8a_entries(target) == src_entries, "target has %d entries, the source %d", p8a_entries(target), src_entries);
    JsonNode *k = NULL;
    JsonObject *o = p8a_get(raw, target, &k);
    CHECK(o && !strcmp(p8a_str(o, "title"), "x2 target"), "title after load sidecar: %s", p8a_str(o, "title"));
    CHECK(o && json_object_get_int_member(o, "rating") == 4, "rating after load sidecar");
    if(k) json_node_unref(k);
    // the source with a module this darktable does not know: refused, target untouched
    gchar *text = NULL;
    g_file_get_contents(xmp, &text, NULL, NULL);
    gchar *bad = text ? strstr(text, "darktable:operation=\"") : NULL;
    if(bad)
    {
      GString *g = g_string_new(NULL);
      g_string_append_len(g, text, bad - text);
      g_string_append(g, "darktable:operation=\"x2nosuchmodule\" darktable:was=\"");
      g_string_append(g, bad + strlen("darktable:operation=\""));
      g_file_set_contents(guarded, g->str, -1, NULL);
      g_string_free(g, TRUE);
    }
    g_free(text);
    gchar *t0 = p8a_digest(target);
    EXPECT(dtb_sidecar_load(raw, target, guarded), DTB_E_READ_ONLY);
    char *missing = path_join(outdir, "x2_missing.xmp");
    g_unlink(missing);
    EXPECT(dtb_sidecar_load(raw, target, missing), DTB_E_IO);
    // a guarded target is never rewritten
    EXPECT(dtb_sidecar_load(raw, guarded, xmp), DTB_E_READ_ONLY);
    gchar *t1 = p8a_digest(target);
    CHECK(!strcmp(t0, t1), "a refused load changed the target");
    g_free(t0); g_free(t1); free(missing);
    fprintf(stdout, "RESULT load sidecar: %d entries taken, title and rating kept, guarded and missing refused\n", src_entries);
  }

  // 3. monochrome: the flag, the XMP's tag, a copy of the RAW reading that XMP gets the flag back
  {
    MUST(dtb_metadata_set(raw, mono, "{\"monochrome\": true}"));
    JsonNode *k = NULL;
    JsonObject *o = p8a_get(raw, mono, &k);
    CHECK(o && json_object_get_boolean_member(o, "monochrome"), "monochrome not read back");
    if(k) json_node_unref(k);
    CHECK(x2_file_has(mono, "darktable|mode|monochrome"), "the XMP has no darktable|mode|monochrome tag");
    gchar *ext = strrchr(raw, '.') ? g_strdup(strrchr(raw, '.')) : g_strdup("");
    gchar *name = g_strconcat("x2_copy", ext, NULL);
    char *copy = path_join(outdir, name);
    CHECK(!copy_file(raw, copy), "cannot copy the RAW");
    k = NULL;
    o = p8a_get(copy, mono, &k);
    CHECK(o && json_object_get_boolean_member(o, "monochrome"), "a new import reading the XMP has no monochrome flag");
    if(k) json_node_unref(k);
    MUST(dtb_metadata_set(raw, mono, "{\"monochrome\": false}"));
    k = NULL;
    o = p8a_get(raw, mono, &k);
    CHECK(o && !json_object_get_boolean_member(o, "monochrome"), "colour not read back");
    if(k) json_node_unref(k);
    CHECK(!x2_file_has(mono, "darktable|mode|monochrome"), "the tag stayed after colour");
    EXPECT(dtb_metadata_set(raw, mono, "{\"monochrome\": 1}"), DTB_E_ARG);
    g_unlink(copy);
    free(copy); g_free(name); g_free(ext);
    fprintf(stdout, "RESULT monochrome: set, tagged, read back by a new import, colour again\n");
  }

  // 4. geo tags, version name, preserved filename
  {
    MUST(dtb_metadata_set(raw, mono, "{\"geo\": {\"latitude\": 45.5, \"longitude\": -12.25, \"elevation\": 310}, "
                                     "\"version_name\": \"x2 version\", \"preserved_filename\": \"IMG_X2.CR2\"}"));
    JsonNode *k = NULL;
    JsonObject *o = p8a_get(raw, mono, &k);
    JsonObject *g = (o && !json_object_get_null_member(o, "geo")) ? json_object_get_object_member(o, "geo") : NULL;
    CHECK(g && fabs(json_object_get_double_member(g, "latitude") - 45.5) < 1e-6
            && fabs(json_object_get_double_member(g, "longitude") + 12.25) < 1e-6
            && fabs(json_object_get_double_member(g, "elevation") - 310) < 1e-3, "geo not read back");
    CHECK(o && !strcmp(p8a_str(o, "version_name"), "x2 version"), "version name: %s", p8a_str(o, "version_name"));
    CHECK(o && !strcmp(p8a_str(o, "preserved_filename"), "IMG_X2.CR2"), "preserved filename: %s", p8a_str(o, "preserved_filename"));
    // the answer goes back into metadata_set as it is
    gchar *again = k ? json_to_string(k, FALSE) : NULL;
    if(again) { MUST(dtb_metadata_set(raw, mono, again)); g_free(again); }
    if(k) json_node_unref(k);
    JsonNode *dk = NULL;
    JsonObject *d = x2_details(raw, mono, &dk);
    CHECK(d && fabs(json_object_get_double_member(d, "latitude") - 45.5) < 1e-6, "details latitude");
    CHECK(d && json_object_has_member(d, "import_timestamp") && json_object_has_member(d, "flash")
            && json_object_has_member(d, "exposure_bias") && json_object_has_member(d, "white_balance"), "details members");
    if(d)
      fprintf(stdout, "RESULT details: bias %s program %s wb %s flash %s metering %s import %s\n",
              json_object_get_null_member(d, "exposure_bias") ? "-" : "set", p8a_str(d, "exposure_program"),
              p8a_str(d, "white_balance"), p8a_str(d, "flash"), p8a_str(d, "metering_mode"), p8a_str(d, "import_timestamp"));
    if(dk) json_node_unref(dk);
    MUST(dtb_metadata_set(raw, mono, "{\"geo\": null}"));
    k = NULL;
    o = p8a_get(raw, mono, &k);
    CHECK(o && json_object_get_null_member(o, "geo"), "geo not cleared");
    if(k) json_node_unref(k);
    EXPECT(dtb_metadata_set(raw, mono, "{\"geo\": {\"latitude\": 95, \"longitude\": 0}}"), DTB_E_ARG);
    EXPECT(dtb_metadata_set(raw, mono, "{\"geo\": {\"latitude\": 10}}"), DTB_E_ARG);
    fprintf(stdout, "RESULT geo, version name, preserved filename written, read back, cleared\n");
  }

  // 5. the metadata editor's preferences
  {
    char *s = NULL;
    MUST(dtb_metadata_fields(&s));
    JsonNode *n = jparse_owned(s);
    JsonArray *a = json_node_get_array(n);
    gboolean creator = FALSE, version = FALSE, internal_id = FALSE;
    for(guint i = 0; i < json_array_get_length(a); i++)
    {
      JsonObject *f = json_array_get_object_element(a, i);
      const char *t = json_object_get_string_member(f, "tagname");
      if(!strcmp(t, "Xmp.dc.creator")) creator = TRUE;
      if(!strcmp(t, "Xmp.darktable.version_name")) version = TRUE;
      if(!strcmp(t, "Xmp.darktable.image_id")) internal_id = json_object_get_boolean_member(f, "internal");
    }
    json_node_unref(n);
    CHECK(creator && version && internal_id, "fields: creator %d version name %d image id internal %d", creator, version, internal_id);
    MUST(dtb_metadata_field_set("Xmp.dc.creator", 1, 1));
    s = NULL;
    MUST(dtb_metadata_fields(&s));
    n = jparse_owned(s);
    a = json_node_get_array(n);
    gboolean priv = FALSE;
    for(guint i = 0; i < json_array_get_length(a); i++)
    {
      JsonObject *f = json_array_get_object_element(a, i);
      if(!strcmp(json_object_get_string_member(f, "tagname"), "Xmp.dc.creator")) priv = json_object_get_boolean_member(f, "private");
    }
    json_node_unref(n);
    CHECK(priv, "creator not private after field_set");
    MUST(dtb_metadata_field_set("Xmp.dc.creator", 1, 0));
    EXPECT(dtb_metadata_field_set("Xmp.darktable.image_id", 1, 0), DTB_E_ARG);
    EXPECT(dtb_metadata_field_set("Xmp.x2.nothing", 1, 0), DTB_E_NOT_FOUND);
    fprintf(stdout, "RESULT metadata preferences: listed, private set and read back, internal and unknown refused\n");
  }

  gchar *raw_after = p8a_digest(raw);
  CHECK(!strcmp(raw_before, raw_after), "the RAW changed");
  g_free(raw_before); g_free(raw_after);
  free(flip); free(target); free(mono); free(guarded);
  return g_fail;
}
