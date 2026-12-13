// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief X8b (preferences recheck), part of the test driver:
 * dtb_test.c includes this file after dtb_test_x8.c.
 *
 *   x8bopencl <raw> <xmp> <outdir>  C86: desktop's "OpenCL scheduling
 *              profile" and "OpenCL fast mode" through dtb_conf_set: a
 *              misspelt profile and a bad boolean are refused and change
 *              nothing; every profile and both fast mode values read back.
 *              Then OpenCL is started with the runner's library
 *              (DTB_TEST_OCL_LIB, PoCL, as C4d) after "very fast GPU" and
 *              fast mode were set: darktable applies "very fast GPU" after
 *              its first start on a new device setup (which on desktop sets
 *              the profile back to "default") and built its kernels in fast
 *              mode; each profile set while OpenCL runs is the profile
 *              darktable applies at once (dtb_opencl_info
 *              "scheduling_profile"). x8b_opencl.txt
 */

static int cmd_x8bopencl(const char *raw, const char *xmp, const char *outdir)
{
  (void)raw; (void)xmp;
  const char *prof = "opencl_scheduling_profile";
  GString *out = g_string_new("brief X8b, C86: OpenCL scheduling profile and fast mode, x86_64 Linux CI runner (PoCL), not phone numbers\n");
  // 1. refusals change nothing
  MUST(dtb_conf_set(prof, "default"));
  CHECK(dtb_conf_set(prof, "Very fast GPU") == DTB_E_ARG, "a misspelt profile was taken");
  CHECK(dtb_conf_set(prof, "fast") == DTB_E_ARG, "a profile darktable does not offer was taken");
  CHECK(dtb_conf_set("opencl_fast", "1") == DTB_E_ARG, "\"1\" was taken as a boolean");
  {
    gchar *s = x8_get(prof);
    CHECK(!strcmp(s, "default"), "a refusal changed the profile: %s", s);
    g_free(s);
  }
  // 2. read back
  {
    static const char *const kv[][2] = {
      { "opencl_scheduling_profile", "multiple GPUs" }, { "opencl_scheduling_profile", "very fast GPU" },
      { "opencl_scheduling_profile", "default" }, { "opencl_fast", "true" }, { "opencl_fast", "false" },
    };
    int ok = 0;
    for(size_t i = 0; i < G_N_ELEMENTS(kv); i++)
    {
      MUST(dtb_conf_set(kv[i][0], kv[i][1]));
      gchar *s = x8_get(kv[i][0]);
      CHECK(!strcmp(s, kv[i][1]), "%s set to %s reads %s", kv[i][0], kv[i][1], s);
      ok += !strcmp(s, kv[i][1]);
      g_free(s);
    }
    fprintf(stdout, "RESULT read back %d/%d\n", ok, (int)G_N_ELEMENTS(kv));
    g_string_append_printf(out, "read back %d/%d\n", ok, (int)G_N_ELEMENTS(kv));
  }
  // 3. applied by darktable's OpenCL
  const char *lib = g_getenv("DTB_TEST_OCL_LIB");
  CHECK(lib && lib[0] == '/', "DTB_TEST_OCL_LIB names the runner's OpenCL library by absolute path (got %s)", lib ? lib : "nothing");
  if(!lib || lib[0] != '/') return 1;
  MUST(dtb_conf_set(prof, "very fast GPU"));
  MUST(dtb_conf_set("opencl_fast", "true"));
  MUST(dtb_opencl_library(lib));
  char *s = NULL;
  MUST(dtb_opencl_set(1, &s));
  g_string_append_printf(out, "after the start: %s\n", s);
  JsonNode *n;
  JsonObject *o = p4b_obj(s, &n);
  const gboolean running = json_object_get_boolean_member(o, "running");
  CHECK(running, "OpenCL running with %s", lib);
  const char *applied = json_object_get_null_member(o, "scheduling_profile") ? "null" : json_object_get_string_member(o, "scheduling_profile");
  CHECK(!strcmp(applied, "very fast GPU"), "the profile chosen before the start is applied after it (got %s)", applied);
  CHECK(json_object_get_boolean_member(o, "fast_mode"), "fast mode chosen before the start: the kernels were built in fast mode");
  fprintf(stdout, "RESULT after start: running %d, profile %s, fast mode %d\n", running, applied,
          (int)json_object_get_boolean_member(o, "fast_mode"));
  json_node_unref(n);
  {
    gchar *v = x8_get(prof);
    CHECK(!strcmp(v, "very fast GPU"), "darktablerc keeps the chosen profile after the start (got %s)", v);
    g_free(v);
  }
  static const char *const order[] = { "default", "multiple GPUs", "very fast GPU", "default" };
  int ok = 0;
  for(size_t i = 0; i < G_N_ELEMENTS(order); i++)
  {
    MUST(dtb_conf_set(prof, order[i]));
    MUST(dtb_opencl_info(&s));
    o = p4b_obj(s, &n);
    const char *now = json_object_get_null_member(o, "scheduling_profile") ? "null" : json_object_get_string_member(o, "scheduling_profile");
    CHECK(!strcmp(now, order[i]), "set %s while OpenCL runs, darktable applies %s", order[i], now);
    ok += !strcmp(now, order[i]);
    g_string_append_printf(out, "set %s -> applied %s\n", order[i], now);
    json_node_unref(n);
  }
  fprintf(stdout, "RESULT applied while running %d/%d\n", ok, (int)G_N_ELEMENTS(order));
  gchar *path = path_join(outdir, "x8b_opencl.txt");
  CHECK(g_file_set_contents(path, out->str, -1, NULL), "write %s", path);
  g_string_free(out, TRUE);
  return g_fail;
}
