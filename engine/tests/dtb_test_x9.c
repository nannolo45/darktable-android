// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief X9 (geotagging's date/time), part of the test driver:
 * dtb_test.c includes this file after dtb_test_x2.c (it uses p8a's and x2's
 * helpers).
 *
 *   x9datetime <raw> <xmp> <outdir>   C84: dtb_metadata_get answers the
 *        photo's capture date/time (the RAW's EXIF on a photo without a
 *        sidecar); dtb_metadata_set "datetime" (desktop's geotagging "apply
 *        offset" / "apply date/time", common/image.c dt_image_set_datetime)
 *        writes it to the sidecar's exif:DateTimeOriginal, read back by
 *        metadata_get, by a session (dtb_image_info) and by a new import of a
 *        copy of the RAW reading that sidecar; milliseconds kept; together
 *        with geo in one call (GPX apply with an offset); the edit's history
 *        unchanged; malformed values refused and the sidecar left as it was;
 *        the RAW unchanged
 */

static const char *x9_datetime(JsonObject *o)
{
  return (o && json_object_has_member(o, "datetime") && !json_object_get_null_member(o, "datetime"))
             ? json_object_get_string_member(o, "datetime") : NULL;
}

static int cmd_x9datetime(const char *raw, const char *xmp, const char *outdir)
{
  gchar *raw_before = p8a_digest(raw);
  char *fresh = path_join(outdir, "x9_fresh.xmp");
  char *edit = path_join(outdir, "x9_edit.xmp");
  g_unlink(fresh);
  CHECK(!copy_file(xmp, edit), "cannot copy the test edit");

  // 1. the capture date/time of a photo without a sidecar: the RAW's own
  gchar *original = NULL;
  {
    JsonNode *k = NULL;
    JsonObject *o = p8a_get(raw, fresh, &k);
    const char *d = x9_datetime(o);
    CHECK(d && strlen(d) >= 19 && d[4] == ':' && d[7] == ':' && d[10] == ' ', "no capture date/time: %s", d ? d : "(null)");
    original = g_strdup(d ? d : "");
    if(k) json_node_unref(k);
    fprintf(stdout, "RESULT capture date/time of the RAW: %s\n", original);
  }

  // 2. a new date/time on the test edit: sidecar, metadata_get, session, a new import; history unchanged
  {
    const int e0 = p8a_entries(edit);
    MUST(dtb_metadata_set(raw, edit, "{\"datetime\": \"2021:03:04 05:06:07\"}"));
    CHECK(p8a_entries(edit) == e0, "history entries %d -> %d", e0, p8a_entries(edit));
    CHECK(x2_file_has(edit, "DateTimeOriginal=\"2021:03:04 05:06:07"), "the sidecar has no exif:DateTimeOriginal 2021:03:04 05:06:07");
    JsonNode *k = NULL;
    JsonObject *o = p8a_get(raw, edit, &k);
    const char *d = x9_datetime(o);
    CHECK(d && !strncmp(d, "2021:03:04 05:06:07", 19), "metadata_get: %s", d ? d : "(null)");
    // the answer goes back into metadata_set as it is
    gchar *again = k ? json_to_string(k, FALSE) : NULL;
    if(again) { MUST(dtb_metadata_set(raw, edit, again)); g_free(again); }
    if(k) json_node_unref(k);
    // a session of the photo sees it
    MUST(dtb_open(raw, edit));
    char *s = NULL;
    MUST(dtb_image_info(&s));
    JsonNode *n = jparse_owned(s);
    JsonObject *ex = json_object_get_object_member(json_node_get_object(n), "exif");
    const char *sd = (ex && !json_object_get_null_member(ex, "datetime")) ? json_object_get_string_member(ex, "datetime") : "";
    CHECK(!strncmp(sd, "2021-03-04T05:06:07", 19), "session datetime: %s", sd);
    json_node_unref(n);
    dtb_close();
    // a copy of the RAW, new to the library, reading the sidecar gets the date/time back
    gchar *ext = strrchr(raw, '.') ? g_strdup(strrchr(raw, '.')) : g_strdup("");
    gchar *name = g_strconcat("x9_copy", ext, NULL);
    char *copy = path_join(outdir, name);
    CHECK(!copy_file(raw, copy), "cannot copy the RAW");
    k = NULL;
    o = p8a_get(copy, edit, &k);
    d = x9_datetime(o);
    CHECK(d && !strncmp(d, "2021:03:04 05:06:07", 19), "a new import reading the sidecar: %s", d ? d : "(null)");
    if(k) json_node_unref(k);
    g_unlink(copy);
    free(copy); g_free(name); g_free(ext);
    fprintf(stdout, "RESULT date/time written to the sidecar, read back by metadata_get, a session and a new import; history kept\n");
  }

  // 3. milliseconds, and date/time with geo in one call (desktop's "apply offset and geo-location")
  {
    MUST(dtb_metadata_set(raw, edit, "{\"datetime\": \"2021:03:04 06:06:07.250\", "
                                     "\"geo\": {\"latitude\": 46.25, \"longitude\": 7.5, \"elevation\": null}}"));
    JsonNode *k = NULL;
    JsonObject *o = p8a_get(raw, edit, &k);
    const char *d = x9_datetime(o);
    CHECK(d && !strcmp(d, "2021:03:04 06:06:07.250"), "milliseconds: %s", d ? d : "(null)");
    JsonObject *g = (o && !json_object_get_null_member(o, "geo")) ? json_object_get_object_member(o, "geo") : NULL;
    CHECK(g && fabs(json_object_get_double_member(g, "latitude") - 46.25) < 1e-6
            && fabs(json_object_get_double_member(g, "longitude") - 7.5) < 1e-6, "geo with the date/time not read back");
    if(k) json_node_unref(k);
    fprintf(stdout, "RESULT milliseconds kept; date/time and geo in one call\n");
  }

  // 4. refusals change nothing
  {
    gchar *t0 = p8a_digest(edit);
    static const char *const bad[] = {
      "{\"datetime\": \"2021-03-04 05:06:07\"}", "{\"datetime\": \"2021:13:04 05:06:07\"}",
      "{\"datetime\": \"2021:03:04 25:06:07\"}", "{\"datetime\": \"2021:03:04\"}", "{\"datetime\": \"yesterday\"}",
      "{\"datetime\": 20210304}", "{\"datetime\": null}", "{\"datetime\": \"2021:03:04 05:06:07.1234567\"}",
      "{\"datetime\": \"2021:03:04 05:06:07\", \"geo\": {\"latitude\": 95, \"longitude\": 0}}",
    };
    for(size_t i = 0; i < G_N_ELEMENTS(bad); i++) EXPECT(dtb_metadata_set(raw, edit, bad[i]), DTB_E_ARG);
    gchar *t1 = p8a_digest(edit);
    CHECK(!strcmp(t0, t1), "a refused date/time changed the sidecar");
    g_free(t0); g_free(t1);
    fprintf(stdout, "RESULT %d malformed values refused, the sidecar unchanged\n", (int)G_N_ELEMENTS(bad));
  }

  // 5. back to the RAW's own date/time
  {
    gchar *back = g_strdup_printf("{\"datetime\": \"%s\"}", original);
    MUST(dtb_metadata_set(raw, edit, back));
    g_free(back);
    JsonNode *k = NULL;
    JsonObject *o = p8a_get(raw, edit, &k);
    const char *d = x9_datetime(o);
    CHECK(d && !strncmp(d, original, 19), "restored: %s, expected %s", d ? d : "(null)", original);
    if(k) json_node_unref(k);
  }

  gchar *raw_after = p8a_digest(raw);
  CHECK(!strcmp(raw_before, raw_after), "the RAW changed");
  g_free(raw_before); g_free(raw_after); g_free(original);
  free(fresh); free(edit);
  return g_fail;
}
