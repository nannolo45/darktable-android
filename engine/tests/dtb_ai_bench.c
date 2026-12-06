// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Brief P10a: darktable's AI features through the bridge, from a shell: the
 * Linux test build and the Android emulator (adb shell) run the same
 * program, and their outputs are compared (tools/p10a-compare.py). Uses only
 * dtbridge.h.
 *
 *   dtb_ai_bench <engine root> <work dir> <folder of .dtmodel files> <out dir> [<raw> <xmp>]
 *
 * <engine root> holds share/darktable and lib/darktable (an installed prefix
 * or an unpacked engine archive). Prints one "RESULT <what> <json>" line per
 * step and the benchmark's text; exit status 0 when every step ran.
 */
#include "dtbridge.h"

#include <glib.h>
#include <glib/gstdio.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int g_fail = 0;

static void step(const char *what, const int r, char *json)
{
  if(r == DTB_OK) fprintf(stdout, "RESULT %s %s\n", what, json ? json : "");
  else { fprintf(stdout, "FAIL %s: %d %s\n", what, r, dtb_last_error()); g_fail = 1; }
  dtb_free(json);
}

int main(int argc, char **argv)
{
  if(argc != 5 && argc != 7)
  {
    fprintf(stderr, "usage: dtb_ai_bench <engine root> <work dir> <dtmodel folder> <out dir> [<raw> <xmp>]\n");
    return 2;
  }
  setvbuf(stdout, NULL, _IOLBF, 0);
  const char *root = argv[1], *work = argv[2], *models = argv[3], *out = argv[4];
  g_mkdir_with_parents(work, 0755);
  g_mkdir_with_parents(out, 0755);
  gchar *md = g_build_filename(work, "ai-models", NULL);
  g_setenv("DTB_AI_MODELS_DIR", md, TRUE);
  gchar *configdir = g_build_filename(work, "config", NULL);
  gchar *cachedir = g_build_filename(work, "cache", NULL);
  gchar *datadir = g_build_filename(root, "share", "darktable", NULL);
  gchar *moduledir = g_build_filename(root, "lib", "darktable", NULL);
  gchar *library = g_build_filename(work, "library.db", NULL);
  gchar *tmpdir = g_build_filename(work, "tmp", NULL);
  const dtb_paths_t p = { configdir, cachedir, datadir, moduledir, tmpdir, library };
  if(dtb_init(&p, 0) != DTB_OK) { fprintf(stdout, "FAIL init: %s\n", dtb_last_error()); return 1; }

  char *s = NULL;
  int r = dtb_ai_info(&s);
  step("info", r, s);
  GDir *dir = g_dir_open(models, 0, NULL);
  const char *name;
  while(dir && (name = g_dir_read_name(dir)))
  {
    if(!g_str_has_suffix(name, ".dtmodel")) continue;
    gchar *f = g_build_filename(models, name, NULL);
    s = NULL;
    r = dtb_ai_model_install(f, &s);
    gchar *what = g_strdup_printf("install %s", name);
    step(what, r, s);
    g_free(what);
    g_free(f);
  }
  if(dir) g_dir_close(dir);

  // the outputs to compare between platforms: synthetic picture and, with a raw, the open image
  gchar *args = g_strdup_printf("{\"source\":\"synthetic\",\"out_dir\":\"%s\"}", out);
  s = NULL;
  r = dtb_ai_benchmark(args, &s);
  g_free(args);
  if(r == DTB_OK) fprintf(stdout, "BENCHMARK-JSON %s\n", s);
  step("benchmark_synthetic", r, NULL);
  dtb_free(s);

  if(argc == 7)
  {
    r = dtb_open(argv[5], argv[6]);
    step("open", r, NULL);
    if(r == DTB_OK)
    {
      static const char *const tasks[] = { "mask", "denoise", "upscale", "rawdenoise" };
      static const char *const ext[] = { "pgm", "ppm", "ppm", "pgm" };
      for(int k = 0; k < 4; k++)
      {
        gchar *o = g_strdup_printf("%s/session_%s.%s", out, tasks[k], ext[k]);
        gchar *a = k == 3 ? g_strdup_printf("{\"crop\":1024,\"out\":\"%s\"}", o)
                          : g_strdup_printf("{\"source\":\"session\",\"size\":%d,\"out\":\"%s\"}", k == 2 ? 512 : k == 1 ? 1224 : 1536, o);
        s = NULL;
        r = dtb_ai_run(tasks[k], a, &s);
        gchar *what = g_strdup_printf("session_%s", tasks[k]);
        step(what, r, s);
        g_free(what);
        g_free(a);
        g_free(o);
      }
      dtb_close();
    }
  }
  dtb_shutdown();
  fprintf(stdout, "RESULT exit %d\n", g_fail);
  return g_fail;
}
