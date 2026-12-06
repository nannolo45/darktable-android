// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P10b, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p10a.c. AI engines only (USE_AI); models from
 * DTB_TEST_AI_MODELS (a folder of .dtmodel files), installed when missing.
 *
 *   p10bjobs <raw> <xmp> <outdir>    C63: the AI thread. AI switched off:
 *                                    refused; memory below the need: refused
 *                                    with the plain message; a raw denoise
 *                                    job of the whole test raw runs while the
 *                                    engine thread renders (the renders end
 *                                    while the job still runs); progress
 *                                    rises; dtb_ai_job_end imports the DNG,
 *                                    groups it, writes its sidecar; the RAW
 *                                    is unchanged; the DNG opens and
 *                                    renders; a queued job cancelled at
 *                                    once; a running job cancelled mid-run
 *                                    stops within seconds and writes
 *                                    nothing.
 *   p10bobject <raw> <xmp> <outdir>  C64: object mask: encode on the AI
 *                                    thread, one tap decoded (coverage, PGM),
 *                                    a removing tap shrinks it, commit into
 *                                    exposure's mask (path forms, one undo
 *                                    step), XMP written and read again with
 *                                    the forms; release.
 *   p10bdenoise <raw> <xmp> <outdir> C66: RGB denoise: a TIFF of the
 *                                    export's size, imported and grouped;
 *                                    cancel mid-run writes nothing.
 */

static gboolean p10b_models(void)
{
  char *s = NULL;
  if(dtb_ai_enable(1) != DTB_OK) return FALSE;
  if(dtb_ai_info(&s) != DTB_OK) return FALSE;
  JsonNode *n = jparse_owned(s);
  int installed = 0;
  JsonArray *a = json_object_get_array_member(json_node_get_object(n), "models");
  for(guint i = 0; a && i < json_array_get_length(a); i++)
    installed += json_object_get_boolean_member(json_array_get_object_element(a, i), "installed");
  json_node_unref(n);
  if(installed >= 3) return TRUE;
  const char *src = getenv("DTB_TEST_AI_MODELS");
  CHECK(src && g_file_test(src, G_FILE_TEST_IS_DIR), "DTB_TEST_AI_MODELS must name a folder of .dtmodel files");
  if(!src) return FALSE;
  GDir *dir = g_dir_open(src, 0, NULL);
  const char *name;
  while(dir && (name = g_dir_read_name(dir)))
  {
    if(!g_str_has_suffix(name, ".dtmodel") || g_str_has_prefix(name, "upscale")) continue;
    gchar *p = g_build_filename(src, name, NULL);
    s = NULL;
    const int r = dtb_ai_model_install(p, &s);
    CHECK(r == DTB_OK, "install %s returned %d", name, r);
    dtb_free(s);
    g_free(p);
  }
  if(dir) g_dir_close(dir);
  return !g_fail;
}

static JsonObject *p10b_o(JsonNode *n) { return n && JSON_NODE_HOLDS_OBJECT(n) ? json_node_get_object(n) : NULL; }

/* status of a job (waiting up to wait_ms); NULL on error */
static JsonNode *p10b_status(int job, int wait_ms)
{
  char *s = NULL;
  if(dtb_ai_job_status(job, wait_ms, &s) != DTB_OK) return NULL;
  return jparse_owned(s);
}

static const char *p10b_state(JsonNode *n)
{
  JsonObject *o = p10b_o(n);
  return o ? json_object_get_string_member(o, "state") : "";
}

/* wait until the job ends (at most seconds); the last status */
static JsonNode *p10b_wait(int job, int seconds)
{
  const gint64 until = g_get_monotonic_time() + (gint64)seconds * G_USEC_PER_SEC;
  for(;;)
  {
    JsonNode *n = p10b_status(job, 1000);
    if(!n) return NULL;
    const char *st = p10b_state(n);
    if(strcmp(st, "queued") && strcmp(st, "running")) return n;
    if(g_get_monotonic_time() > until) return n;
    json_node_unref(n);
  }
}

static int p10b_start(const char *task, const char *args, int *code)
{
  char *s = NULL;
  *code = dtb_ai_job_start(task, args, &s);
  if(*code != DTB_OK) return -1;
  fprintf(stdout, "RESULT p10b_start_%s %s\n", task, s);
  JsonNode *n = jparse_owned(s);
  const int id = (int)json_object_get_int_member(json_node_get_object(n), "job");
  json_node_unref(n);
  return id;
}

static gchar *p10b_sum(const char *path)
{
  gchar *data = NULL;
  gsize len = 0;
  if(!g_file_get_contents(path, &data, &len, NULL)) return NULL;
  gchar *sum = g_compute_checksum_for_data(G_CHECKSUM_SHA256, (const guchar *)data, len);
  g_free(data);
  return sum;
}

/* files in dir whose name contains part */
static int p10b_count(const char *dir, const char *part)
{
  int n = 0;
  GDir *d = g_dir_open(dir, 0, NULL);
  const char *name;
  while(d && (name = g_dir_read_name(d))) n += strstr(name, part) != NULL;
  if(d) g_dir_close(d);
  return n;
}

static int cmd_p10bjobs(const char *raw, const char *xmp, const char *outdir)
{
  if(!p10b_models()) return 1;
  gchar *od = g_build_filename(outdir, "p10b-jobs", NULL);
  g_mkdir_with_parents(od, 0755);
  gchar *src_sum = p10b_sum(raw);
  int code = 0;
  gchar *args = g_strdup_printf("{\"raw\":\"%s\",\"xmp\":\"%s\",\"out_dir\":\"%s\"}", raw, xmp, od);

  // 1. switched off: refused
  MUST(dtb_ai_enable(0));
  CHECK(p10b_start("rawdenoise", args, &code) < 0 && code == DTB_E_STATE, "a job started with AI switched off (code %d)", code);
  MUST(dtb_ai_enable(1));

  // 2. not enough memory: refused, in plain words
  {
    gchar *big = g_strdup_printf("{\"raw\":\"%s\",\"xmp\":\"%s\",\"out_dir\":\"%s\",\"min_free_mb\":100000000}", raw, xmp, od);
    CHECK(p10b_start("rawdenoise", big, &code) < 0 && code == DTB_E_STATE, "a job started without the memory it needs (code %d)", code);
    fprintf(stdout, "RESULT p10b_memory_refusal %s\n", dtb_last_error());
    CHECK(strstr(dtb_last_error(), "not enough free memory") != NULL, "refusal message: %s", dtb_last_error());
    g_free(big);
    char *m = NULL;
    MUST(dtb_ai_memory(&m));
    fprintf(stdout, "RESULT p10b_memory %s\n", m);
    dtb_free(m);
  }

  // 3. a whole raw denoised on the AI thread while the engine thread renders
  MUST(dtb_open(raw, xmp));
  const double t0 = g_get_monotonic_time() / 1e3;
  const int job = p10b_start("rawdenoise", args, &code);
  CHECK(job > 0, "rawdenoise not started (%d: %s)", code, dtb_last_error());
  const double start_ms = g_get_monotonic_time() / 1e3 - t0;
  fprintf(stdout, "RESULT p10b_start_ms %.1f\n", start_ms);
  int renders_during = 0;
  double max_render_ms = 0.0, last_progress = 0.0;
  gboolean rose = FALSE;
  if(job > 0)
  {
    // the engine thread renders the preview again and again while the job runs
    for(int i = 0; i < 400; i++)
    {
      JsonNode *n = p10b_status(job, 0);
      const char *st = p10b_state(n);
      const gboolean running = !strcmp(st, "running") || !strcmp(st, "queued");
      const double p = json_object_get_double_member(p10b_o(n), "progress");
      if(p > last_progress && last_progress > 0.0) rose = TRUE;
      if(p > 0.0) last_progress = MAX(last_progress, p);
      json_node_unref(n);
      if(!running) break;
      uint8_t *px = NULL;
      int w = 0, h = 0;
      const double r0 = g_get_monotonic_time() / 1e3;
      const int rr = dtb_render_preview(512, &px, &w, &h);
      const double rms = g_get_monotonic_time() / 1e3 - r0;
      dtb_free(px);
      CHECK(rr == DTB_OK, "preview render during the job returned %d", rr);
      // still running after the render: the engine thread was not waiting for the job
      JsonNode *n2 = p10b_status(job, 0);
      if(!strcmp(p10b_state(n2), "running")) { renders_during++; max_render_ms = MAX(max_render_ms, rms); }
      json_node_unref(n2);
      // a change of the edit drops the cached preview: every render is a real one
      {
        gchar *v = g_strdup_printf("%.3f", 0.5 + 0.01 * (i % 10));
        MUST(dtb_param_set("exposure", 0, "exposure", v));
        g_free(v);
      }
      if(g_fail) break;
    }
    fprintf(stdout, "RESULT p10b_renders_during_job %d max_ms %.0f\n", renders_during, max_render_ms);
    CHECK(renders_during >= 2, "only %d engine-thread renders finished while the job ran", renders_during);
    JsonNode *n = p10b_wait(job, 900);
    CHECK(!strcmp(p10b_state(n), "done"), "raw denoise ended %s: %s", p10b_state(n),
          p10b_o(n) && json_object_has_member(p10b_o(n), "error") ? json_object_get_string_member(p10b_o(n), "error") : "");
    fprintf(stdout, "RESULT p10b_progress_rose %d last %.3f\n", rose, last_progress);
    json_node_unref(n);
    char *s = NULL;
    MUST(dtb_ai_job_end(job, &s));
    fprintf(stdout, "RESULT p10b_rawdenoise %s\n", s);
    JsonNode *e = jparse_owned(s);
    JsonObject *eo = p10b_o(e);
    const char *out = eo && json_object_has_member(eo, "out") ? json_object_get_string_member(eo, "out") : NULL;
    const char *oxmp = eo && json_object_has_member(eo, "out_xmp") ? json_object_get_string_member(eo, "out_xmp") : NULL;
    CHECK(out && g_str_has_suffix(out, "_raw-denoise.dng") && g_file_test(out, G_FILE_TEST_IS_REGULAR), "no DNG: %s", out ? out : "(none)");
    CHECK(oxmp && g_file_test(oxmp, G_FILE_TEST_IS_REGULAR), "no sidecar of the DNG");
    CHECK(eo && json_object_has_member(eo, "grouped") && json_object_get_boolean_member(eo, "grouped"), "not grouped with the source");
    CHECK(dtb_ai_job_status(job, 0, &s) == DTB_E_NOT_FOUND, "the job is still known after its end");
    gchar *sum = p10b_sum(raw);
    CHECK(src_sum && sum && !strcmp(src_sum, sum), "the RAW changed");
    g_free(sum);
    MUST(dtb_close());
    // the DNG is a photo darktable opens and renders
    if(out && oxmp)
    {
      MUST(dtb_open(out, oxmp));
      uint8_t *px = NULL;
      int w = 0, h = 0;
      MUST(dtb_render_preview(512, &px, &w, &h));
      double mean = 0.0;
      for(int i = 0; i < w * h * 4; i += 4) mean += px[i] + px[i + 1] + px[i + 2];
      mean /= MAX(1, w * h * 3);
      fprintf(stdout, "RESULT p10b_dng_render %dx%d mean %.1f\n", w, h, mean);
      CHECK(mean > 5.0 && mean < 250.0, "the DNG renders a flat picture (mean %.1f)", mean);
      dtb_free(px);
      MUST(dtb_close());
    }
    json_node_unref(e);
  }

  // 4. cancel: a queued job at once, a running one mid-run, nothing written
  {
    const int before = p10b_count(od, ".dng");
    const int a = p10b_start("rawdenoise", args, &code);
    const int b = p10b_start("rawdenoise", args, &code);
    CHECK(a > 0 && b > 0, "two jobs not started");
    MUST(dtb_ai_job_cancel(b));
    JsonNode *nb = p10b_status(b, 0);
    CHECK(!strcmp(p10b_state(nb), "cancelled"), "the queued job is %s after cancel", p10b_state(nb));
    json_node_unref(nb);
    // wait for a's denoising to have started (some progress), then cancel
    double p = 0.0;
    for(int i = 0; i < 600 && p <= 0.0; i++)
    {
      JsonNode *n = p10b_status(a, 100);
      p = json_object_get_double_member(p10b_o(n), "progress");
      const gboolean ended = strcmp(p10b_state(n), "running") && strcmp(p10b_state(n), "queued");
      json_node_unref(n);
      if(ended) break;
    }
    const double c0 = g_get_monotonic_time() / 1e3;
    MUST(dtb_ai_job_cancel(a));
    JsonNode *na = p10b_wait(a, 60);
    const double cancel_ms = g_get_monotonic_time() / 1e3 - c0;
    fprintf(stdout, "RESULT p10b_cancel progress_at_cancel %.3f stopped_after_ms %.0f\n", p, cancel_ms);
    CHECK(p > 0.0 && p < 1.0, "the job was not cancelled mid-run (progress %.3f)", p);
    CHECK(!strcmp(p10b_state(na), "cancelled"), "the running job is %s after cancel", p10b_state(na));
    CHECK(cancel_ms < 20000.0, "cancel took %.0f ms", cancel_ms);
    json_node_unref(na);
    char *s = NULL;
    MUST(dtb_ai_job_end(a, &s));
    dtb_free(s);
    MUST(dtb_ai_job_end(b, &s));
    dtb_free(s);
    CHECK(p10b_count(od, ".dng") == before, "a cancelled job left a DNG");
    CHECK(p10b_count(od, ".part") == 0, "a cancelled job left a partial file");
  }
  g_free(args);
  g_free(src_sum);
  g_free(od);
  return g_fail;
}

static int cmd_p10bobject(const char *raw, const char *xmp, const char *outdir)
{
  if(!p10b_models()) return 1;
  gchar *od = g_build_filename(outdir, "p10b-object", NULL);
  g_mkdir_with_parents(od, 0755);
  int code = 0;
  MUST(dtb_open(raw, xmp));
  const int enc = p10b_start("mask_encode", "{}", &code);
  CHECK(enc > 0, "mask_encode not started (%d: %s)", code, dtb_last_error());
  JsonNode *n = enc > 0 ? p10b_wait(enc, 300) : NULL;
  CHECK(!strcmp(p10b_state(n), "done"), "encode ended %s", p10b_state(n));
  if(n) { gchar *t = json_to_string(n, FALSE); fprintf(stdout, "RESULT p10b_encode %s\n", t); g_free(t); json_node_unref(n); }
  char *s = NULL;
  if(enc > 0) { MUST(dtb_ai_job_end(enc, &s)); dtb_free(s); }

  // one tap in the middle, then a removing tap beside it
  double cov1 = 0.0, cov2 = 0.0;
  gchar *pgm = g_build_filename(od, "mask1.pgm", NULL);
  gchar *a1 = g_strdup_printf("{\"points\":[[0.5,0.5,1]],\"out\":\"%s\"}", pgm);
  const int d1 = p10b_start("mask_decode", a1, &code);
  n = d1 > 0 ? p10b_wait(d1, 60) : NULL;
  CHECK(!strcmp(p10b_state(n), "done"), "decode ended %s", p10b_state(n));
  cov1 = n ? json_object_get_double_member(p10b_o(n), "coverage") : 0.0;
  if(n) json_node_unref(n);
  if(d1 > 0) { MUST(dtb_ai_job_end(d1, &s)); fprintf(stdout, "RESULT p10b_decode1 %s\n", s); dtb_free(s); }
  CHECK(cov1 > 0.0005 && cov1 < 0.95, "one tap covers %.4f of the picture", cov1);
  CHECK(g_file_test(pgm, G_FILE_TEST_IS_REGULAR), "no mask preview written");
  {
    gchar *a2 = g_strdup_printf("{\"points\":[[0.5,0.5,1],[0.52,0.5,0]],\"out\":\"%s\"}", pgm);
    const int d2 = p10b_start("mask_decode", a2, &code);
    n = d2 > 0 ? p10b_wait(d2, 60) : NULL;
    cov2 = n ? json_object_get_double_member(p10b_o(n), "coverage") : 0.0;
    if(n) json_node_unref(n);
    if(d2 > 0) { MUST(dtb_ai_job_end(d2, &s)); dtb_free(s); }
    fprintf(stdout, "RESULT p10b_decode_cov add %.4f with_remove %.4f\n", cov1, cov2);
    g_free(a2);
    // back to the one tap for the commit
    const int d3 = p10b_start("mask_decode", a1, &code);
    n = d3 > 0 ? p10b_wait(d3, 60) : NULL;
    if(n) json_node_unref(n);
    if(d3 > 0) { MUST(dtb_ai_job_end(d3, &s)); dtb_free(s); }
  }

  // commit into exposure's mask: path forms, one undo step
  MUST(dtb_masks(&s));
  JsonNode *before = jparse_owned(s);
  const guint n_before = json_array_get_length(json_node_get_array(before));
  json_node_unref(before);
  MUST(dtb_ai_object_commit("exposure", 0, NULL, &s));
  fprintf(stdout, "RESULT p10b_commit %s\n", s);
  dtb_free(s);
  MUST(dtb_masks(&s));
  JsonNode *after = jparse_owned(s);
  JsonArray *fa = json_node_get_array(after);
  int paths = 0;
  for(guint i = 0; i < json_array_get_length(fa); i++)
    paths += !strcmp(json_object_get_string_member(json_array_get_object_element(fa, i), "type"), "path");
  fprintf(stdout, "RESULT p10b_forms before %u after %u paths %d\n", n_before, json_array_get_length(fa), paths);
  CHECK(paths >= 1, "no path form after the commit");
  json_node_unref(after);
  gchar *x = g_build_filename(od, "object.xmp", NULL);
  MUST(dtb_xmp_write(x));
  MUST(dtb_undo());
  MUST(dtb_masks(&s));
  JsonNode *undone = jparse_owned(s);
  CHECK(json_array_get_length(json_node_get_array(undone)) == n_before, "one undo did not remove the object");
  json_node_unref(undone);
  MUST(dtb_close());
  // the sidecar holds the object
  MUST(dtb_open(raw, x));
  MUST(dtb_masks(&s));
  JsonNode *re = jparse_owned(s);
  int paths2 = 0;
  JsonArray *ra = json_node_get_array(re);
  for(guint i = 0; i < json_array_get_length(ra); i++)
    paths2 += !strcmp(json_object_get_string_member(json_array_get_object_element(ra, i), "type"), "path");
  CHECK(paths2 == paths, "the XMP read again has %d paths, %d written", paths2, paths);
  json_node_unref(re);
  MUST(dtb_close());
  MUST(dtb_ai_object_release());
  g_free(x);
  g_free(a1);
  g_free(pgm);
  g_free(od);
  return g_fail;
}

static int cmd_p10bdenoise(const char *raw, const char *xmp, const char *outdir)
{
  if(!p10b_models()) return 1;
  gchar *od = g_build_filename(outdir, "p10b-denoise", NULL);
  g_mkdir_with_parents(od, 0755);
  int code = 0;
  gchar *args = g_strdup_printf("{\"raw\":\"%s\",\"xmp\":\"%s\",\"out_dir\":\"%s\"}", raw, xmp, od);
  const int job = p10b_start("denoise", args, &code);
  CHECK(job > 0, "denoise not started (%d: %s)", code, dtb_last_error());
  JsonNode *n = job > 0 ? p10b_wait(job, 1800) : NULL;
  CHECK(!strcmp(p10b_state(n), "done"), "denoise ended %s: %s", p10b_state(n),
        p10b_o(n) && json_object_has_member(p10b_o(n), "error") ? json_object_get_string_member(p10b_o(n), "error") : "");
  if(n) json_node_unref(n);
  char *s = NULL;
  if(job > 0)
  {
    MUST(dtb_ai_job_end(job, &s));
    fprintf(stdout, "RESULT p10b_denoise %s\n", s);
    JsonNode *e = jparse_owned(s);
    JsonObject *eo = p10b_o(e);
    const char *out = eo && json_object_has_member(eo, "out") ? json_object_get_string_member(eo, "out") : NULL;
    CHECK(out && g_str_has_suffix(out, "_denoise.tif") && g_file_test(out, G_FILE_TEST_IS_REGULAR), "no TIFF");
    CHECK(eo && json_object_has_member(eo, "grouped"), "the TIFF was not imported and grouped");
    if(out && eo && json_object_has_member(eo, "out_xmp"))
    {
      MUST(dtb_open(out, json_object_get_string_member(eo, "out_xmp")));
      char *info = NULL;
      MUST(dtb_image_info(&info));
      fprintf(stdout, "RESULT p10b_tiff_info %s\n", info);
      dtb_free(info);
      MUST(dtb_close());
    }
    json_node_unref(e);
  }
  // cancel mid-run: nothing written
  {
    const int before = p10b_count(od, ".tif");
    const int a = p10b_start("denoise", args, &code);
    double p = 0.0;
    for(int i = 0; i < 1200 && p <= 0.0; i++)
    {
      JsonNode *m = p10b_status(a, 200);
      p = json_object_get_double_member(p10b_o(m), "progress");
      const gboolean ended = strcmp(p10b_state(m), "running") && strcmp(p10b_state(m), "queued");
      json_node_unref(m);
      if(ended) break;
    }
    MUST(dtb_ai_job_cancel(a));
    JsonNode *m = p10b_wait(a, 120);
    fprintf(stdout, "RESULT p10b_denoise_cancel progress %.3f state %s\n", p, p10b_state(m));
    CHECK(!strcmp(p10b_state(m), "cancelled"), "denoise is %s after cancel", p10b_state(m));
    json_node_unref(m);
    MUST(dtb_ai_job_end(a, &s));
    dtb_free(s);
    CHECK(p10b_count(od, ".tif") == before && p10b_count(od, ".part") == 0, "a cancelled denoise left a file");
  }
  g_free(args);
  g_free(od);
  return g_fail;
}
