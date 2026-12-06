// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P10a, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p9c.c.
 *
 *   p10aai <raw> <xmp> <outdir>  C62: darktable's AI features through the
 *                                bridge, in an engine built with USE_AI
 *                                (DTA_AI=1). The .dtmodel files are taken
 *                                from DTB_TEST_AI_MODELS (a folder) and
 *                                installed with dtb_ai_model_install; then
 *                                one object mask on a synthetic picture
 *                                whose object is known (IoU against it),
 *                                one on the test raw, one RGB denoise, one
 *                                2x upscale, one raw denoise of a sensor
 *                                crop, and each model file once directly on
 *                                ONNX Runtime per execution provider. The
 *                                outputs are written to <outdir>/p10a for
 *                                comparison with another platform
 *                                (tools/p10a-compare.py).
 */

static JsonObject *p10a_obj(JsonNode *n) { return n && JSON_NODE_HOLDS_OBJECT(n) ? json_node_get_object(n) : NULL; }

static double p10a_num(JsonObject *o, const char *k)
{
  return o && json_object_has_member(o, k) ? json_object_get_double_member(o, k) : NAN;
}

/* run one task; prints "RESULT p10a <task> <json>"; NULL on failure */
static JsonNode *p10a_run(const char *task, const char *args)
{
  char *s = NULL;
  const int r = dtb_ai_run(task, args, &s);
  CHECK(r == DTB_OK, "dtb_ai_run %s %s returned %d", task, args, r);
  if(r != DTB_OK) return NULL;
  fprintf(stdout, "RESULT p10a_%s %s\n", task, s);
  return jparse_owned(s);
}

/* an 8-bit PGM written by the bridge */
static uint8_t *p10a_read_pgm(const char *path, int *w, int *h)
{
  gchar *data = NULL;
  gsize len = 0;
  if(!g_file_get_contents(path, &data, &len, NULL)) return NULL;
  int maxv = 0, off = 0;
  if(sscanf(data, "P5 %d %d %d%n", w, h, &maxv, &off) != 3 || maxv != 255 || (gsize)(off + 1 + *w * *h) > len)
  {
    g_free(data);
    return NULL;
  }
  uint8_t *px = g_malloc((size_t)*w * *h);
  memcpy(px, data + off + 1, (size_t)*w * *h);
  g_free(data);
  return px;
}

static int cmd_p10aai(const char *raw, const char *xmp, const char *outdir)
{
  gchar *od = g_build_filename(outdir, "p10a", NULL);
  g_mkdir_with_parents(od, 0755);
  char *s = NULL;

  MUST(dtb_ai_info(&s));
  fprintf(stdout, "RESULT p10a_info_before %s\n", s);
  JsonNode *info = jparse_owned(s);
  JsonObject *io = p10a_obj(info);
  CHECK(io && json_object_get_boolean_member(io, "built"), "the engine was not built with darktable's AI (USE_AI)");
  CHECK(io && json_object_get_boolean_member(io, "enabled"), "darktable's AI features are not enabled");
  CHECK(io && json_object_has_member(io, "ort_version") && !json_object_get_null_member(io, "ort_version"),
        "ONNX Runtime could not be probed");
  if(info) json_node_unref(info);
  if(g_fail) return 1;

  // install every .dtmodel of DTB_TEST_AI_MODELS
  const char *src = getenv("DTB_TEST_AI_MODELS");
  CHECK(src && g_file_test(src, G_FILE_TEST_IS_DIR), "DTB_TEST_AI_MODELS must name a folder of .dtmodel files");
  if(g_fail) return 1;
  GDir *dir = g_dir_open(src, 0, NULL);
  const char *name;
  int installed = 0;
  while(dir && (name = g_dir_read_name(dir)))
  {
    if(!g_str_has_suffix(name, ".dtmodel")) continue;
    gchar *p = g_build_filename(src, name, NULL);
    s = NULL;
    const int r = dtb_ai_model_install(p, &s);
    CHECK(r == DTB_OK, "install %s returned %d", name, r);
    if(r == DTB_OK) { fprintf(stdout, "RESULT p10a_install %s %s\n", name, s); installed++; }
    dtb_free(s);
    g_free(p);
  }
  if(dir) g_dir_close(dir);
  CHECK(installed >= 4, "%d models installed, 4 expected (mask, denoise, rawdenoise, upscale)", installed);
  MUST(dtb_ai_info(&s));
  fprintf(stdout, "RESULT p10a_info_after %s\n", s);
  dtb_free(s);

  // 1. object mask on the synthetic picture: its disc (centre, radius 0.2 of
  //    each side, the bridge's _synthetic_rgb) is the object the point is in
  {
    gchar *out = g_build_filename(od, "mask_synthetic.pgm", NULL);
    gchar *args = g_strdup_printf("{\"source\":\"synthetic\",\"width\":1536,\"height\":1024,\"x\":0.5,\"y\":0.5,\"out\":\"%s\"}", out);
    JsonNode *n = p10a_run("mask", args);
    int w = 0, h = 0;
    uint8_t *m = n ? p10a_read_pgm(out, &w, &h) : NULL;
    CHECK(m != NULL, "no mask written");
    if(m)
    {
      size_t inter = 0, uni = 0;
      for(int y = 0; y < h; y++)
        for(int x = 0; x < w; x++)
        {
          const float dx = (float)x / w - 0.5f, dy = (float)y / h - 0.5f;
          const gboolean truth = dx * dx + dy * dy < 0.04f;
          const gboolean on = m[(size_t)y * w + x] > 127;
          inter += truth && on;
          uni += truth || on;
        }
      const double iou = uni ? (double)inter / uni : 0.0;
      fprintf(stdout, "RESULT p10a_mask_synthetic_iou %.4f\n", iou);
      CHECK(iou > 0.85, "object mask of the synthetic disc: IoU %.3f, at least 0.85 expected", iou);
      g_free(m);
    }
    if(n) json_node_unref(n);
    g_free(args);
    g_free(out);
  }

  // 2. the test raw: render, encode, one point in the middle
  MUST(dtb_open(raw, xmp));
  {
    gchar *out = g_build_filename(od, "mask_session.pgm", NULL);
    gchar *in = g_build_filename(od, "mask_session_input.ppm", NULL);
    gchar *args = g_strdup_printf("{\"source\":\"session\",\"x\":0.5,\"y\":0.5,\"out\":\"%s\",\"input_out\":\"%s\"}", out, in);
    JsonNode *n = p10a_run("mask", args);
    const double cov = p10a_num(p10a_obj(n), "coverage");
    CHECK(cov > 0.001 && cov < 0.95, "object mask of the test raw covers %.4f of the picture", cov);
    if(n) json_node_unref(n);
    g_free(args); g_free(in); g_free(out);
  }

  // 3. RGB denoise of the test raw's render, about 1 megapixel
  {
    gchar *out = g_build_filename(od, "denoise_session.ppm", NULL);
    gchar *in = g_build_filename(od, "denoise_session_input.ppm", NULL);
    gchar *args = g_strdup_printf("{\"source\":\"session\",\"size\":1224,\"out\":\"%s\",\"input_out\":\"%s\"}", out, in);
    JsonNode *n = p10a_run("denoise", args);
    const double psnr = p10a_num(p10a_obj(n), "psnr_vs_input_db");
    // changed, but the same picture
    CHECK(psnr > 22.0 && psnr < 80.0, "denoise: PSNR against its input %.2f dB, 22..80 expected", psnr);
    if(n) json_node_unref(n);
    g_free(args); g_free(in); g_free(out);
  }

  // 4. 2x upscale of a 512-pixel render
  {
    gchar *out = g_build_filename(od, "upscale_session.ppm", NULL);
    gchar *in = g_build_filename(od, "upscale_session_input.ppm", NULL);
    gchar *args = g_strdup_printf("{\"source\":\"session\",\"size\":512,\"out\":\"%s\",\"input_out\":\"%s\"}", out, in);
    JsonNode *n = p10a_run("upscale", args);
    JsonObject *o = p10a_obj(n);
    CHECK(o && p10a_num(o, "out_width") == 2 * p10a_num(o, "in_width") && p10a_num(o, "out_height") == 2 * p10a_num(o, "in_height"),
          "upscale: the output is not twice the input");
    const double mean = p10a_num(o, "out_mean");
    CHECK(mean > 5.0 && mean < 250.0, "upscale: output mean %.1f", mean);
    if(n) json_node_unref(n);
    g_free(args); g_free(in); g_free(out);
  }

  // 5. raw denoise of a 1024 x 1024 crop of the sensor (one 512 x 512 packed tile of the model)
  if(!g_strcmp0(getenv("DTB_TEST_CLASS"), "bayer"))
  {
    gchar *out = g_build_filename(od, "rawdenoise_crop.pgm", NULL);
    gchar *args = g_strdup_printf("{\"crop\":1024,\"out\":\"%s\"}", out);
    JsonNode *n = p10a_run("rawdenoise", args);
    const double psnr = p10a_num(p10a_obj(n), "psnr_vs_input_db");
    CHECK(psnr > 20.0 && psnr < 99.0, "raw denoise: PSNR against its input %.2f dB, 20..99 expected", psnr);
    if(n) json_node_unref(n);
    g_free(args); g_free(out);
  }
  MUST(dtb_close());

  // 6. each model file directly on ONNX Runtime, per execution provider: a
  //    provider this ONNX Runtime does not have is a result, not a failure
  {
    MUST(dtb_ai_info(&s));
    JsonNode *n = jparse_owned(s);
    const char *mdir = json_object_get_string_member(json_node_get_object(n), "models_dir");
    static const char *const files[] = { "mask-object-sam21-small/encoder.onnx", "denoise-nind/model.onnx",
                                         "rawdenoise-nind/model_bayer.onnx", "upscale-realplksr/model_x2.onnx" };
    static const char *const providers[] = { "CPU", "XNNPACK" };
    for(int f = 0; f < 4; f++)
      for(int p = 0; p < 2; p++)
      {
        gchar *path = g_build_filename(mdir, files[f], NULL);
        gchar *args = g_strdup_printf("{\"model\":\"%s\",\"provider\":\"%s\",\"dim\":256,\"runs\":2}", path, providers[p]);
        char *r = NULL;
        const int rc = dtb_ai_ort_bench(args, &r);
        CHECK(rc == DTB_OK, "ort_bench %s %s returned %d", files[f], providers[p], rc);
        if(rc == DTB_OK)
        {
          fprintf(stdout, "RESULT p10a_ort %s\n", r);
          JsonNode *rn = jparse_owned(r);
          // the CPU provider always works
          if(p == 0) CHECK(json_object_get_boolean_member(json_node_get_object(rn), "ok"), "ONNX Runtime on CPU failed on %s", files[f]);
          json_node_unref(rn);
        }
        g_free(args);
        g_free(path);
      }
    json_node_unref(n);
  }
  g_free(od);
  return g_fail;
}
