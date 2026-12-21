// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * darktable 5.8 external raster masks (x58_rasterfile.c), part of the test
 * driver (dtb_test.c includes it after dtb_test_x9.c):
 *
 *   x58raster <raw> <xmp> <outdir>  C93: rasterfile "info" says none; a
 *        file that is no PNG / PFM refused with history unchanged; "import"
 *        of a PFM (a white rectangle) writes "<raw>.dtdata" beside a copy of
 *        the RAW, puts the entry into the params and is one history item;
 *        "info" then lists the entry, present; "vectorize" adds at least one
 *        path form to the mask manager (dtb_masks lists it) as one history
 *        item; undo takes the forms away again
 */

/* a 3-channel PFM w x h, 0 outside and 1 inside the rectangle x0..x1, y0..y1
 * (fractions; PFM rows run bottom to top) */
static int x58_write_pfm(const char *path, const int w, const int h)
{
  FILE *f = fopen(path, "wb");
  if(!f) return 1;
  fprintf(f, "PF\n%d %d\n-1.0\n", w, h);
  for(int y = h - 1; y >= 0; y--)
    for(int x = 0; x < w; x++)
    {
      const float v = (x > w / 4 && x < 3 * w / 4 && y > h / 4 && y < 3 * h / 4) ? 1.0f : 0.0f;
      const float px[3] = { v, v, v };
      fwrite(px, sizeof(float), 3, f);
    }
  fclose(f);
  return 0;
}

static int x58_paths(void)
{
  char *j = NULL;
  if(dtb_masks(&j)) return -1;
  int n = 0;
  for(const char *p = j; (p = strstr(p, "\"path\"")); p++) n++;
  dtb_free(j);
  return n;
}

static int cmd_x58raster(const char *raw, const char *xmp, const char *outdir)
{
  const char *base = strrchr(raw, '/');
  char *copy = path_join(outdir, base ? base + 1 : raw);
  gchar *side = g_strconcat(copy, ".dtdata", NULL);
  g_unlink(side);
  CHECK(!copy_file(raw, copy), "cannot copy the RAW");
  MUST(dtb_open(copy, xmp));
  int end = 0;
  const int h0 = history_count(&end);

  JsonNode *i0 = action("rasterfile", 0, "info", NULL, DTB_OK);
  const char *src0 = i0 ? json_object_get_string_member(json_node_get_object(i0), "source") : "-";
  fprintf(stdout, "RESULT info before: %s\n", src0);
  CHECK(!strcmp(src0, "none"), "a fresh edit has a raster source: %s", src0);
  if(i0) json_node_unref(i0);

  char *txt = path_join(outdir, "x58-mask.txt");
  g_file_set_contents(txt, "not a mask", -1, NULL);
  gchar *a_txt = g_strdup_printf("{\"path\":\"%s\"}", txt);
  JsonNode *bad = action("rasterfile", 0, "import", a_txt, DTB_E_ARG);
  if(bad) json_node_unref(bad);
  CHECK(history_count(&end) == h0, "a refused import wrote history");

  char *pfm = path_join(outdir, "x58-mask.pfm");
  CHECK(!x58_write_pfm(pfm, 300, 200), "cannot write the PFM");
  gchar *a_pfm = g_strdup_printf("{\"path\":\"%s\"}", pfm);
  JsonNode *im = action("rasterfile", 0, "import", a_pfm, DTB_OK);
  JsonObject *io = im ? json_node_get_object(im) : NULL;
  const char *entry = io ? json_object_get_string_member(io, "entry") : "";
  fprintf(stdout, "RESULT import: entry %s, %d x %d, bpc %d, sidecar %s exists %d\n", entry,
          io ? (int)json_object_get_int_member(io, "width") : -1, io ? (int)json_object_get_int_member(io, "height") : -1,
          io ? (int)json_object_get_int_member(io, "bpc") : -1, io ? json_object_get_string_member(io, "sidecar") : "-",
          g_file_test(side, G_FILE_TEST_IS_REGULAR));
  CHECK(entry[0], "no sidecar entry");
  CHECK(io && json_object_get_int_member(io, "width") == 300 && json_object_get_int_member(io, "height") == 200,
        "the entry is not 300 x 200");
  CHECK(g_file_test(side, G_FILE_TEST_IS_REGULAR), "no %s", side);
  const int h1 = history_count(&end);
  CHECK(h1 == h0 + 1, "import made %d history items", h1 - h0);

  JsonNode *i1 = action("rasterfile", 0, "info", NULL, DTB_OK);
  JsonObject *o1 = i1 ? json_node_get_object(i1) : NULL;
  CHECK(o1 && !strcmp(json_object_get_string_member(o1, "source"), "sidecar")
        && !strcmp(json_object_get_string_member(o1, "entry"), entry) && json_object_get_boolean_member(o1, "present"),
        "info does not list the imported entry as present");
  if(i1) json_node_unref(i1);
  if(im) json_node_unref(im);

  const int p0 = x58_paths();
  JsonNode *v = action("rasterfile", 0, "vectorize", NULL, DTB_OK);
  const int count = v ? (int)json_object_get_int_member(json_node_get_object(v), "count") : -1;
  if(v) json_node_unref(v);
  const int p1 = x58_paths();
  const int h2 = history_count(&end);
  fprintf(stdout, "RESULT vectorize: %d form(s), paths %d -> %d, history %d -> %d\n", count, p0, p1, h1, h2);
  CHECK(count >= 1, "vectorize found no form");
  CHECK(p1 == p0 + count, "dtb_masks lists %d new paths, vectorize said %d", p1 - p0, count);
  CHECK(h2 == h1 + 1, "vectorize made %d history items", h2 - h1);
  MUST(dtb_undo());
  const int p2 = x58_paths();
  fprintf(stdout, "RESULT undo: paths %d\n", p2);
  CHECK(p2 == p0, "undo left %d paths (before %d)", p2, p0);

  MUST(dtb_close());
  g_unlink(side);
  g_unlink(copy);
  g_free(a_txt);
  g_free(a_pfm);
  g_free(side);
  free(copy);
  free(txt);
  free(pfm);
  return g_fail;
}
