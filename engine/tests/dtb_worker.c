// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Brief P10f: dtb_worker, darktable's engine as a command-line worker for a
 * server (LightPhotoLibrary's NAS worker). Uses only dtbridge.h.
 *
 *   dtb_worker --root <engine root> --work <work dir> [--models <dir>]
 *              [--threads n] [--resource-level small|default|large|unrestricted]
 *              [<request.json> | -]
 *
 * <engine root> holds share/darktable and lib/darktable (an unpacked
 * engine-linux tarball or an installed prefix). <work dir> holds darktable's
 * configuration, cache and private library for this worker (created). The
 * request is one JSON object (file or standard input):
 *
 *   { "task": "info" | "export" | "rawdenoise" | "denoise" | "upscale"
 *             | "install" | "bench",
 *     "options": { ... },                      per task, see below
 *     "items": [ { "id": any JSON value, given back in every event,
 *                  "raw": "<image file>",
 *                  "xmp": "<sidecar>" | null (null or absent: <raw>.xmp if it exists),
 *                  "out": "<file to write>"                     or
 *                  "out_dir": "<folder>": the name desktop gives (below) } ],
 *     "files": [ "<x.dtmodel>", ... ] }        install only
 *
 * Options:
 *   export      dtb_export_ex's options (the phone's export): "format" jpeg
 *               (default) | png | tiff | webp, "quality", "bit_depth",
 *               "max_width", "max_height", "upscale", "high_quality",
 *               "profile"
 *   rawdenoise, denoise, upscale   dtb_ai_restore's options ("strength",
 *               "scale", "bit_depth", "compression", "profile",
 *               "preserve_wide_gamut", "input_max")
 *   bench       "denoise_size" (1536), "upscale_size" (512), "raw_crop"
 *               (1024); with an item, raw denoise and an export of it too
 *
 * Names with "out_dir", as desktop's defaults
 * (darktableconfig.xml plugins/lighttable/neural_restore/output_pattern/...):
 *   rawdenoise <name>_raw-denoise.dng, denoise <name>_denoise.tif,
 *   upscale <name>_upscale.tif, then <base>_1.<ext>, _2 ... when taken;
 *   export <name>.<ext of the format> with the same _1, _2 rule.
 *
 * Output: one JSON object per line on standard output, flushed at once:
 *   {"event":"start","task","items":n,"engine":{dtb_engine_info},"ai":{dtb_ai_info}}
 *   {"event":"item","index":i,"id":..,"raw":..}
 *   {"event":"progress","index":i,"id":..,"phase":..,"fraction":f,"overall":f}
 *   {"event":"done","index":i,"id":..,"out":..,"seconds":s,"result":{...}}
 *   {"event":"failed","index":i,"id":..,"code":n,"error":"<why>"}
 *   {"event":"bench","results":{...}}                       bench only
 *   {"event":"end","state":"done"|"failed"|"cancelled","done":n,"failed":n,"seconds":s}
 * Exit status: 0 every item done; 1 one or more failed; 2 a bad request;
 * 3 cancelled; 4 the engine did not start.
 *
 * Cancel: SIGTERM or SIGINT. The running export or model is asked to stop
 * (between modules or tiles), nothing more is started, the partial file is
 * removed, "end" says "cancelled". If the engine has not stopped 20 s after
 * the signal (a long tile), the worker removes the partial file and exits.
 */
#include "dtbridge.h"

#include <errno.h>
#include <glib.h>
#include <glib/gstdio.h>
#include <json-glib/json-glib.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <unistd.h>

static GMutex g_out_lock;
static FILE *g_out = NULL;  // the events; darktable's own prints (dt_print writes to stdout) go to stderr
static gint g_cancel = 0;
static gint64 g_cancel_at = 0;  // monotonic us of the signal
static gchar *volatile g_partial = NULL;  // the temporary file of the item running, for the watchdog
static GMutex g_partial_lock;

static void emit(JsonBuilder *b)
{
  JsonGenerator *g = json_generator_new();
  JsonNode *n = json_builder_get_root(b);
  json_generator_set_root(g, n);
  gchar *s = json_generator_to_data(g, NULL);
  g_mutex_lock(&g_out_lock);
  FILE *o = g_out ? g_out : stdout;
  fputs(s, o);
  fputc('\n', o);
  fflush(o);
  g_mutex_unlock(&g_out_lock);
  g_free(s);
  json_node_unref(n);
  g_object_unref(g);
  g_object_unref(b);
}

static JsonBuilder *ev(const char *name)
{
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "event");
  json_builder_add_string_value(b, name);
  return b;
}

static void add_raw_json(JsonBuilder *b, const char *member, const char *json)
{
  JsonParser *p = json_parser_new();
  json_builder_set_member_name(b, member);
  if(json && json_parser_load_from_data(p, json, -1, NULL))
    json_builder_add_value(b, json_node_copy(json_parser_get_root(p)));
  else
    json_builder_add_null_value(b);
  g_object_unref(p);
}

static void add_id(JsonBuilder *b, int index, JsonNode *id)
{
  json_builder_set_member_name(b, "index");
  json_builder_add_int_value(b, index);
  json_builder_set_member_name(b, "id");
  if(id) json_builder_add_value(b, json_node_copy(id));
  else json_builder_add_null_value(b);
}

/* ---- cancel: signals are taken by one thread with sigwait ------------- */

static gpointer _signal_thread(gpointer data)
{
  sigset_t *set = data;
  int sig = 0;
  while(sigwait(set, &sig) == 0)
  {
    if(g_atomic_int_get(&g_cancel)) continue;
    g_cancel_at = g_get_monotonic_time();
    g_atomic_int_set(&g_cancel, 1);
    dtb_export_cancel();
    dtb_ai_restore_cancel();
    dtb_render_cancel();
    // watchdog: a tile of an upscale can take half a minute
    for(int i = 0; i < 200; i++) g_usleep(100000);
    g_mutex_lock(&g_partial_lock);
    if(g_partial) g_unlink(g_partial);
    g_mutex_unlock(&g_partial_lock);
    JsonBuilder *b = ev("end");
    json_builder_set_member_name(b, "state");
    json_builder_add_string_value(b, "cancelled");
    json_builder_set_member_name(b, "forced");
    json_builder_add_boolean_value(b, TRUE);
    json_builder_end_object(b);
    emit(b);
    _exit(3);
  }
  return NULL;
}

static gboolean cancelled(void)
{
  return g_atomic_int_get(&g_cancel) != 0;
}

/* ---- progress ---------------------------------------------------------- */

typedef struct prog_t
{
  int index;
  JsonNode *id;
  int n_items;
  double last;
  const char *last_phase;
} prog_t;

static void _progress(prog_t *p, const char *phase, double f)
{
  if(f < 0) f = 0;
  if(f > 1) f = 1;
  // one line per 1 % at most, and at every change of phase
  if(p->last_phase && !strcmp(p->last_phase, phase) && f < p->last + 0.01 && f < 1.0) return;
  p->last = f;
  p->last_phase = phase;
  JsonBuilder *b = ev("progress");
  add_id(b, p->index, p->id);
  json_builder_set_member_name(b, "phase");
  json_builder_add_string_value(b, phase);
  json_builder_set_member_name(b, "fraction");
  json_builder_add_double_value(b, f);
  json_builder_set_member_name(b, "overall");
  json_builder_add_double_value(b, (p->index + f) / (double)MAX(p->n_items, 1));
  json_builder_end_object(b);
  emit(b);
}

static void _export_cb(int step, int module, int modules, double fraction, void *user)
{
  static const char *const names[] = { "prepare", "render", "write", "write" };
  _progress(user, names[step < 0 || step > 3 ? 1 : step], fraction);
}

static GMutex g_prog_lock;
static void _ai_cb(const char *phase, double fraction, void *user)
{
  g_mutex_lock(&g_prog_lock);  // the bridge's ticker thread and the engine thread
  _progress(user, phase, fraction);
  g_mutex_unlock(&g_prog_lock);
}

/* ---- names ------------------------------------------------------------- */

static gchar *_free_name(const char *dir, const char *base, const char *ext)
{
  gchar *f = g_strdup_printf("%s/%s.%s", dir, base, ext);
  for(int s = 1; g_file_test(f, G_FILE_TEST_EXISTS) && s < 10000; s++)
  {
    g_free(f);
    f = g_strdup_printf("%s/%s_%d.%s", dir, base, s, ext);
  }
  return f;
}

static gchar *_out_name(const char *task, const char *raw, const char *out_dir, const char *fmt)
{
  gchar *name = g_path_get_basename(raw);
  char *dot = strrchr(name, '.');
  if(dot) *dot = '\0';  // $(FILE.NAME): the name without its extension
  gchar *base = NULL;
  const char *ext = NULL;
  if(!strcmp(task, "rawdenoise")) { base = g_strdup_printf("%s_raw-denoise", name); ext = "dng"; }
  else if(!strcmp(task, "denoise")) { base = g_strdup_printf("%s_denoise", name); ext = "tif"; }
  else if(!strcmp(task, "upscale")) { base = g_strdup_printf("%s_upscale", name); ext = "tif"; }
  else
  {
    base = g_strdup(name);
    ext = !g_strcmp0(fmt, "png") ? "png" : !g_strcmp0(fmt, "tiff") ? "tif" : !g_strcmp0(fmt, "webp") ? "webp" : "jpg";
  }
  gchar *f = _free_name(out_dir, base, ext);
  g_free(base);
  g_free(name);
  return f;
}

static gchar *_partial_of(const char *out)
{
  gchar *dir = g_path_get_dirname(out), *base = g_path_get_basename(out);
  const char *dot = strrchr(base, '.');
  gchar *stem = g_strndup(base, dot ? (gsize)(dot - base) : strlen(base));
  gchar *p = g_strdup_printf("%s/.%s.dtb-part-%d%s", dir, stem, (int)getpid(), dot ? dot : "");
  g_free(dir); g_free(base); g_free(stem);
  return p;
}

static double _now(void)
{
  return g_get_monotonic_time() / 1e6;
}

static long _peak_rss_mb(void)
{
  struct rusage u;
  return getrusage(RUSAGE_SELF, &u) == 0 ? u.ru_maxrss / 1024 : -1;
}

/* ---- bench: the phone benchmark's tasks, numbers per megapixel --------- */

static void _bench_one(JsonBuilder *b, const char *what, const char *task, const char *args)
{
  char *s = NULL;
  const double t0 = _now();
  const int r = dtb_ai_run(task, args, &s);
  json_builder_set_member_name(b, what);
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "ok");
  json_builder_add_boolean_value(b, r == DTB_OK);
  json_builder_set_member_name(b, "seconds");
  json_builder_add_double_value(b, _now() - t0);
  if(r == DTB_OK) add_raw_json(b, "result", s);
  else
  {
    json_builder_set_member_name(b, "error");
    json_builder_add_string_value(b, dtb_last_error());
  }
  json_builder_end_object(b);
  dtb_free(s);
}

int main(int argc, char **argv)
{
  const char *root = NULL, *work = NULL, *models = NULL, *req_path = "-", *level = NULL;
  int threads = 0;
  for(int i = 1; i < argc; i++)
  {
    if(!strcmp(argv[i], "--root") && i + 1 < argc) root = argv[++i];
    else if(!strcmp(argv[i], "--work") && i + 1 < argc) work = argv[++i];
    else if(!strcmp(argv[i], "--models") && i + 1 < argc) models = argv[++i];
    else if(!strcmp(argv[i], "--threads") && i + 1 < argc) threads = atoi(argv[++i]);
    else if(!strcmp(argv[i], "--resource-level") && i + 1 < argc) level = argv[++i];
    else if(argv[i][0] != '-' || !strcmp(argv[i], "-")) req_path = argv[i];
    else
    {
      fprintf(stderr, "unknown argument %s\n", argv[i]);
      return 2;
    }
  }
  // standard output carries the events only: a copy of it for them, and darktable's own prints to stderr
  {
    fflush(stdout);
    const int fd = dup(1);
    if(fd >= 0 && dup2(2, 1) >= 0) g_out = fdopen(fd, "w");
  }
  if(!root || !work)
  {
    fprintf(stderr, "usage: dtb_worker --root <engine root> --work <dir> [--models <dir>] [--threads n] "
                    "[--resource-level l] [request.json | -]\n");
    return 2;
  }

  // the request
  gchar *text = NULL;
  gsize len = 0;
  GError *err = NULL;
  if(!strcmp(req_path, "-"))
  {
    GString *sb = g_string_new(NULL);
    char buf[65536];
    size_t n;
    while((n = fread(buf, 1, sizeof(buf), stdin)) > 0) g_string_append_len(sb, buf, n);
    len = sb->len;
    text = g_string_free(sb, FALSE);
  }
  else if(!g_file_get_contents(req_path, &text, &len, &err))
  {
    fprintf(stderr, "cannot read %s: %s\n", req_path, err->message);
    return 2;
  }
  JsonParser *parser = json_parser_new();
  if(!json_parser_load_from_data(parser, text, len, &err) || !JSON_NODE_HOLDS_OBJECT(json_parser_get_root(parser)))
  {
    JsonBuilder *b = ev("end");
    json_builder_set_member_name(b, "state");
    json_builder_add_string_value(b, "failed");
    json_builder_set_member_name(b, "error");
    json_builder_add_string_value(b, err ? err->message : "the request is not a JSON object");
    json_builder_end_object(b);
    emit(b);
    return 2;
  }
  g_free(text);
  JsonObject *req = json_node_get_object(json_parser_get_root(parser));
  const char *task = json_object_has_member(req, "task") ? json_object_get_string_member(req, "task") : NULL;
  static const char *const tasks[] = { "info", "export", "rawdenoise", "denoise", "upscale", "install", "bench", NULL };
  gboolean task_ok = FALSE;
  for(int i = 0; task && tasks[i]; i++) task_ok |= !strcmp(task, tasks[i]);
  JsonArray *items = json_object_has_member(req, "items") ? json_object_get_array_member(req, "items") : NULL;
  JsonObject *opts = json_object_has_member(req, "options") ? json_object_get_object_member(req, "options") : NULL;
  const gboolean needs_items = task_ok && strcmp(task, "info") && strcmp(task, "install") && strcmp(task, "bench");
  if(!task_ok || (needs_items && (!items || json_array_get_length(items) == 0)))
  {
    JsonBuilder *b = ev("end");
    json_builder_set_member_name(b, "state");
    json_builder_add_string_value(b, "failed");
    json_builder_set_member_name(b, "error");
    json_builder_add_string_value(b, !task_ok ? "unknown or missing task" : "no items");
    json_builder_end_object(b);
    emit(b);
    return 2;
  }
  gchar *opts_json = NULL;
  if(opts)
  {
    JsonNode *n = json_node_new(JSON_NODE_OBJECT);
    json_node_set_object(n, opts);
    opts_json = json_to_string(n, FALSE);
    json_node_unref(n);
  }

  // signals: blocked in every thread (the engine's inherit the mask), taken by one
  static sigset_t set;
  sigemptyset(&set);
  sigaddset(&set, SIGTERM);
  sigaddset(&set, SIGINT);
  pthread_sigmask(SIG_BLOCK, &set, NULL);
  g_thread_new("dtb-worker-signals", _signal_thread, &set);

  // the engine
  g_mkdir_with_parents(work, 0755);
  if(models) g_setenv("DTB_AI_MODELS_DIR", models, TRUE);
  gchar *configdir = g_build_filename(work, "config", NULL);
  gchar *cachedir = g_build_filename(work, "cache", NULL);
  gchar *tmpdir = g_build_filename(work, "tmp", NULL);
  // a library of its own per process: two workers never share a database
  gchar *library = g_strdup(":memory:");
  gchar *datadir = g_build_filename(root, "share", "darktable", NULL);
  gchar *moduledir = g_build_filename(root, "lib", "darktable", NULL);
  g_mkdir_with_parents(tmpdir, 0755);
  const dtb_paths_t paths = { configdir, cachedir, datadir, moduledir, tmpdir, library };
  gchar *init_opts = level ? g_strdup_printf("{\"resource_level\":\"%s\"}", level) : NULL;
  const double t_start = _now();
  if(dtb_init_ex(&paths, threads, init_opts) != DTB_OK)
  {
    JsonBuilder *b = ev("end");
    json_builder_set_member_name(b, "state");
    json_builder_add_string_value(b, "failed");
    json_builder_set_member_name(b, "error");
    json_builder_add_string_value(b, dtb_last_error());
    json_builder_end_object(b);
    emit(b);
    return 4;
  }
  const double t_init = _now() - t_start;

  char *engine = NULL, *ai = NULL;
  dtb_engine_info(&engine);
  dtb_ai_info(&ai);
  const int n_items = items ? (int)json_array_get_length(items) : 0;
  {
    JsonBuilder *b = ev("start");
    json_builder_set_member_name(b, "task");
    json_builder_add_string_value(b, task);
    json_builder_set_member_name(b, "items");
    json_builder_add_int_value(b, n_items);
    json_builder_set_member_name(b, "init_seconds");
    json_builder_add_double_value(b, t_init);
    add_raw_json(b, "engine", engine);
    add_raw_json(b, "ai", ai);
    json_builder_end_object(b);
    emit(b);
  }
  dtb_free(engine);

  int done = 0, failed = 0;
  if(!strcmp(task, "info"))
  {
    // the start line said it all
  }
  else if(!strcmp(task, "install"))
  {
    JsonArray *files = json_object_has_member(req, "files") ? json_object_get_array_member(req, "files") : NULL;
    for(guint i = 0; files && i < json_array_get_length(files) && !cancelled(); i++)
    {
      const char *f = json_array_get_string_element(files, i);
      char *s = NULL;
      const double t0 = _now();
      const int r = dtb_ai_model_install(f, &s);
      JsonNode *idn = json_node_new(JSON_NODE_VALUE);
      json_node_set_string(idn, f);
      JsonBuilder *b = ev(r == DTB_OK ? "done" : "failed");
      add_id(b, i, idn);
      if(r == DTB_OK)
      {
        json_builder_set_member_name(b, "seconds");
        json_builder_add_double_value(b, _now() - t0);
        add_raw_json(b, "result", s);
        done++;
      }
      else
      {
        json_builder_set_member_name(b, "code");
        json_builder_add_int_value(b, r);
        json_builder_set_member_name(b, "error");
        json_builder_add_string_value(b, dtb_last_error());
        failed++;
      }
      json_builder_end_object(b);
      emit(b);
      json_node_unref(idn);
      dtb_free(s);
    }
    // what is installed now
    dtb_free(ai);
    ai = NULL;
    dtb_ai_info(&ai);
    JsonBuilder *b = ev("models");
    add_raw_json(b, "ai", ai);
    json_builder_end_object(b);
    emit(b);
  }
  else if(!strcmp(task, "bench"))
  {
    // sizes of whole tiles (denoise 768 px, upscale 512 px with overlap): a smaller picture costs a whole tile and
    // inflates the time per megapixel (C65: a 256 px upscale took as long as a 512 px one)
    const int dsize = opts && json_object_has_member(opts, "denoise_size")
                          ? (int)json_object_get_int_member(opts, "denoise_size") : 1536;
    const int usize = opts && json_object_has_member(opts, "upscale_size")
                          ? (int)json_object_get_int_member(opts, "upscale_size") : 512;
    const int crop = opts && json_object_has_member(opts, "raw_crop")
                         ? (int)json_object_get_int_member(opts, "raw_crop") : 1024;
    JsonBuilder *b = ev("bench");
    json_builder_set_member_name(b, "results");
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "threads");
    json_builder_add_int_value(b, threads);
    json_builder_set_member_name(b, "cpus");
    json_builder_add_int_value(b, (int)sysconf(_SC_NPROCESSORS_ONLN));
    gchar *a = g_strdup_printf("{\"source\":\"synthetic\",\"width\":%d,\"height\":%d}", dsize, dsize);
    if(!cancelled()) _bench_one(b, "denoise", "denoise", a);
    g_free(a);
    a = g_strdup_printf("{\"source\":\"synthetic\",\"width\":%d,\"height\":%d}", usize, usize);
    if(!cancelled()) _bench_one(b, "upscale", "upscale", a);
    g_free(a);
    if(n_items > 0 && !cancelled())
    {
      JsonObject *it = json_array_get_object_element(items, 0);
      const char *raw = json_object_get_string_member(it, "raw");
      const char *xmp = json_object_has_member(it, "xmp") && !json_object_get_null_member(it, "xmp")
                            ? json_object_get_string_member(it, "xmp") : NULL;
      if(dtb_open(raw, xmp) == DTB_OK)
      {
        a = g_strdup_printf("{\"crop\":%d}", crop);
        _bench_one(b, "rawdenoise", "rawdenoise", a);
        g_free(a);
        gchar *out = g_build_filename(tmpdir, "bench-export.jpg", NULL);
        const double t0 = _now();
        const int r = dtb_export_ex(out, "{\"format\":\"jpeg\",\"quality\":90,\"max_width\":1920,\"max_height\":1920}",
                                    NULL, NULL);
        json_builder_set_member_name(b, "export_1920");
        json_builder_begin_object(b);
        json_builder_set_member_name(b, "ok");
        json_builder_add_boolean_value(b, r == DTB_OK);
        json_builder_set_member_name(b, "seconds");
        json_builder_add_double_value(b, _now() - t0);
        char *info = NULL;
        if(dtb_image_info(&info) == DTB_OK) add_raw_json(b, "image", info);
        dtb_free(info);
        json_builder_end_object(b);
        g_unlink(out);
        g_free(out);
        dtb_close();
      }
    }
    json_builder_set_member_name(b, "peak_rss_mb");
    json_builder_add_int_value(b, _peak_rss_mb());
    json_builder_end_object(b);
    json_builder_end_object(b);
    emit(b);
    done = 1;
  }
  else
  {
    const gboolean is_export = !strcmp(task, "export");
    const char *fmt = opts && json_object_has_member(opts, "format") ? json_object_get_string_member(opts, "format") : "jpeg";
    for(int i = 0; i < n_items && !cancelled(); i++)
    {
      JsonNode *itn = json_array_get_element(items, i);
      JsonObject *it = JSON_NODE_HOLDS_OBJECT(itn) ? json_node_get_object(itn) : NULL;
      JsonNode *id = it && json_object_has_member(it, "id") ? json_object_get_member(it, "id") : NULL;
      const char *raw = it && json_object_has_member(it, "raw") ? json_object_get_string_member(it, "raw") : NULL;
      const char *xmp = it && json_object_has_member(it, "xmp") && !json_object_get_null_member(it, "xmp")
                            ? json_object_get_string_member(it, "xmp") : NULL;
      const char *out = it && json_object_has_member(it, "out") ? json_object_get_string_member(it, "out") : NULL;
      const char *out_dir = it && json_object_has_member(it, "out_dir") ? json_object_get_string_member(it, "out_dir") : NULL;
      {
        JsonBuilder *b = ev("item");
        add_id(b, i, id);
        json_builder_set_member_name(b, "raw");
        if(raw) json_builder_add_string_value(b, raw);
        else json_builder_add_null_value(b);
        json_builder_end_object(b);
        emit(b);
      }
      int r = DTB_OK;
      char *res = NULL;
      gchar *target = NULL;
      const char *why = NULL;
      const double t0 = _now();
      if(!raw || (!out && !out_dir)) { r = DTB_E_ARG; why = "an item needs raw and out or out_dir"; }
      if(r == DTB_OK && out_dir && g_mkdir_with_parents(out_dir, 0755) != 0) { r = DTB_E_IO; why = "cannot create out_dir"; }
      if(r == DTB_OK)
      {
        target = out ? g_strdup(out) : _out_name(task, raw, out_dir, fmt);
        gchar *dir = g_path_get_dirname(target);
        g_mkdir_with_parents(dir, 0755);
        g_free(dir);
        r = dtb_open(raw, xmp);
      }
      if(r == DTB_OK)
      {
        gchar *partial = _partial_of(target);
        g_mutex_lock(&g_partial_lock);
        g_partial = partial;
        g_mutex_unlock(&g_partial_lock);
        prog_t p = { i, id, n_items, -1.0, NULL };
        if(is_export) r = dtb_export_ex(target, opts_json, _export_cb, &p);
        else r = dtb_ai_restore(task, target, opts_json, _ai_cb, &p, &res);
        g_mutex_lock(&g_partial_lock);
        g_partial = NULL;
        g_mutex_unlock(&g_partial_lock);
        g_unlink(partial);  // the bridge removes it; a crash-safe second time
        g_free(partial);
        if(r == DTB_OK && is_export)
        {
          char *info = NULL;
          dtb_image_info(&info);
          res = info;
        }
        dtb_close();
      }
      if(r == DTB_E_CANCELLED || (r != DTB_OK && cancelled()))
      {
        JsonBuilder *c = ev("cancelled");
        add_id(c, i, id);
        json_builder_set_member_name(c, "stop_seconds");  // from the signal to the engine giving the item up
        json_builder_add_double_value(c, (g_get_monotonic_time() - g_cancel_at) / 1e6);
        json_builder_end_object(c);
        emit(c);
        dtb_free(res);
        g_free(target);
        break;
      }
      JsonBuilder *b = ev(r == DTB_OK ? "done" : "failed");
      add_id(b, i, id);
      if(r == DTB_OK)
      {
        json_builder_set_member_name(b, "out");
        json_builder_add_string_value(b, target);
        json_builder_set_member_name(b, "seconds");
        json_builder_add_double_value(b, _now() - t0);
        json_builder_set_member_name(b, "peak_rss_mb");
        json_builder_add_int_value(b, _peak_rss_mb());
        add_raw_json(b, "result", res);
        done++;
      }
      else
      {
        json_builder_set_member_name(b, "code");
        json_builder_add_int_value(b, r);
        json_builder_set_member_name(b, "error");
        json_builder_add_string_value(b, why ? why : dtb_last_error());
        failed++;
      }
      json_builder_end_object(b);
      emit(b);
      dtb_free(res);
      g_free(target);
    }
  }
  dtb_free(ai);

  const gboolean was_cancelled = cancelled();
  JsonBuilder *b = ev("end");
  json_builder_set_member_name(b, "state");
  json_builder_add_string_value(b, was_cancelled ? "cancelled" : failed ? "failed" : "done");
  json_builder_set_member_name(b, "done");
  json_builder_add_int_value(b, done);
  json_builder_set_member_name(b, "failed");
  json_builder_add_int_value(b, failed);
  json_builder_set_member_name(b, "seconds");
  json_builder_add_double_value(b, _now() - t_start);
  json_builder_set_member_name(b, "peak_rss_mb");
  json_builder_add_int_value(b, _peak_rss_mb());
  json_builder_end_object(b);
  if(was_cancelled)
  {
    // nothing to keep (the library is in memory, the partial file is gone): leave at once, the engine's shutdown
    // after a stop is not worth waiting for
    emit(b);
    fflush(NULL);
    _exit(3);
  }
  // shut the engine down before the last line: a cancel signal after it changes nothing
  dtb_shutdown();
  emit(b);
  g_free(opts_json);
  g_object_unref(parser);
  return was_cancelled ? 3 : failed ? 1 : 0;
}
