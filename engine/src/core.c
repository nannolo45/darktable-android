// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: errors, JSON helpers, lifecycle, engine information and
 * thread control (Engine API v1, section 2.1).
 *
 * The bridge drives upstream darktable, started without its desktop
 * interface. Where upstream code assumes the desktop interface, the bridge
 * does the non-interface part of that code itself; each place says which
 * upstream function it follows. Nothing in upstream is changed.
 */
#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include <glib/gstdio.h>
#include <sched.h>
#include <sys/syscall.h>
#include <unistd.h>

#include "dtb_internal.h"

#include "common/database.h"
#include "common/metadata.h"
#include "common/styles.h"
#include "control/conf.h"
#include "imageio/imageio_common.h"
#include "imageio/imageio_module.h"

#include <omp.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static gboolean _allowed_now(cpu_set_t *set);

/* common/styles.c; not declared in common/styles.h */
void dt_import_default_styles(const char *folder);

dtb_session_t dtb_S;
gboolean dtb_inited = FALSE;

/* brief P10b: one message per thread (the AI thread has its own) */
static __thread char g_err[2048];
/* brief P10b: the engine thread (the one that called dtb_init) */
static GThread *g_engine_thread = NULL;
static gchar *g_argv_store[48];
static int g_init_threads = 0;      // darktable.num_openmp_threads after dt_init
static cpu_set_t g_init_cpus;       // the engine thread's CPUs at dtb_init
static gboolean g_have_init_cpus = FALSE;
static GArray *g_thread_cpus = NULL;  // CPUs set by dtb_set_thread_cpus

int dtb__err(int code, const char *fmt, ...)
{
  va_list ap;
  va_start(ap, fmt);
  vsnprintf(g_err, sizeof(g_err), fmt, ap);
  va_end(ap);
  return code;
}

const char *dtb_last_error(void) { return g_err; }

gboolean dtb__on_engine_thread(void)
{
  return g_engine_thread == NULL || g_thread_self() == g_engine_thread;
}
void dtb_free(void *p) { g_free(p); }

char *dtb__json_finish(JsonBuilder *b)
{
  JsonGenerator *gen = json_generator_new();
  JsonNode *root = json_builder_get_root(b);
  json_generator_set_root(gen, root);
  gchar *s = json_generator_to_data(gen, NULL);
  json_node_free(root);
  g_object_unref(gen);
  g_object_unref(b);
  return s;
}

JsonNode *dtb__json_parse(const char *text)
{
  if(!text)
  {
    dtb__err(DTB_E_ARG, "no JSON given");
    return NULL;
  }
  GError *e = NULL;
  JsonNode *n = json_from_string(text, &e);
  if(!n)
  {
    dtb__err(DTB_E_ARG, "invalid JSON: %s", e ? e->message : "empty");
    if(e) g_error_free(e);
  }
  return n;
}

/* ------------------------------------------------------------------ */
/* lifecycle                                                          */

double dtb__t(void)
{
  return g_get_monotonic_time() * 1e-3;
}

void dtb__tlog(const char *what, const double t0)
{
  static int on = -1;
  if(on < 0) on = g_getenv("DTB_TIMING") != NULL;
  if(on) fprintf(stderr, "DTB_TIMING %s %.3f\n", what, dtb__t() - t0);
}

/* data.db.lock in the configuration folder (common/database.c,
 * _lock_single_database) holds the pid of the process that opened data.db.
 * Android ends an app's process without darktable's clean-up, so the file
 * stays behind. darktable takes such a file over only when the pid is dead
 * (kill() gives ESRCH) or, on Linux, when /proc/<pid>/cmdline lacks
 * "darktable". On Android both checks call a stale file live: the pid is soon
 * reused by another app, kill() then gives EPERM, and /proc hides other apps'
 * processes. dt_init then fails at every start until that pid ends. The
 * configuration folder is the app's own: the lock is kept only when its pid
 * is another live process with exactly this process's command line (a second
 * process of the same program); otherwise it is stale and removed here. An
 * empty or unreadable lock (process ended between creating and writing it)
 * is removed too. */
static gboolean dtb__same_program(const int pid)
{
  gchar *mine = NULL, *theirs = NULL;
  gsize nm = 0, nt = 0;
  gchar fn[64];
  snprintf(fn, sizeof(fn), "/proc/%d/cmdline", pid);
  gboolean same = FALSE;
  if(g_file_get_contents("/proc/self/cmdline", &mine, &nm, NULL)
     && g_file_get_contents(fn, &theirs, &nt, NULL))
    same = nm == nt && nm > 0 && memcmp(mine, theirs, nm) == 0;
  g_free(mine);
  g_free(theirs);
  return same;
}

static void dtb__clear_stale_lock(const char *configdir)
{
  gchar *lock = g_build_filename(configdir, "data.db.lock", NULL);
  gchar *text = NULL;
  if(g_file_test(lock, G_FILE_TEST_EXISTS))
  {
    const int pid = g_file_get_contents(lock, &text, NULL, NULL) && text ? atoi(text) : 0;
    const gboolean live = pid > 0 && pid != (int)getpid() && dtb__same_program(pid);
    if(!live)
    {
      if(g_unlink(lock) == 0)
        fprintf(stderr, "dtbridge: removed stale data.db.lock (pid %d)\n", pid);
      else
        fprintf(stderr, "dtbridge: could not remove stale data.db.lock (pid %d)\n", pid);
    }
  }
  g_free(text);
  g_free(lock);
}

int dtb_init(const dtb_paths_t *p, int threads)
{
  return dtb_init_ex(p, threads, NULL);
}

int dtb_init_ex(const dtb_paths_t *p, int threads, const char *options_json)
{
  if(dtb_inited) return dtb__err(DTB_E_STATE, "already initialised");
  g_engine_thread = g_thread_self();
  if(!p || !p->datadir || !p->moduledir || !p->configdir || !p->cachedir || !p->library)
    return dtb__err(DTB_E_ARG, "configdir, cachedir, datadir, moduledir and library are required");
  if(threads < 0) return dtb__err(DTB_E_ARG, "threads must be >= 0");

  // P2g report section 5, point 3: darktable sizes its thread count from
  // omp_get_num_procs() at dt_init. LLVM's OpenMP runtime (the NDK's
  // libomp) counts the CPUs of the affinity mask it finds when it starts,
  // so a process started in a small cpuset (an app started in the
  // background) would keep that small count for its whole life. With
  // affinity handling disabled it counts the online CPUs. Effective only
  // when the runtime has not started yet; the caller's own setting wins.
  // GCC's libgomp (Linux) ignores the variable: there the count follows the
  // mask the process has when the library loads.
  g_setenv("KMP_AFFINITY", "disabled", FALSE);

  int argc = 0;
  gchar **a = g_argv_store;
  a[argc++] = g_strdup("dtbridge");
  a[argc++] = g_strdup("--library");    a[argc++] = g_strdup(p->library);
  a[argc++] = g_strdup("--configdir");  a[argc++] = g_strdup(p->configdir);
  a[argc++] = g_strdup("--cachedir");   a[argc++] = g_strdup(p->cachedir);
  a[argc++] = g_strdup("--datadir");    a[argc++] = g_strdup(p->datadir);
  a[argc++] = g_strdup("--moduledir");  a[argc++] = g_strdup(p->moduledir);
  if(p->tmpdir) { a[argc++] = g_strdup("--tmpdir"); a[argc++] = g_strdup(p->tmpdir); }
  if(threads > 0)
  {
    a[argc++] = g_strdup("--threads");
    a[argc++] = g_strdup_printf("%d", threads);
  }
  // as darktable-cli (cli/main.c): the engine itself never writes a sidecar;
  // only dtb_xmp_write() does, after the version guard
  a[argc++] = g_strdup("--conf");
  a[argc++] = g_strdup("write_sidecar_files=never");
#ifdef HAVE_AI
  // brief P10a: darktable's AI features on (they are off by default on desktop, a preference), models in the
  // app's own files (DTB_AI_MODELS_DIR, or <configdir>/ai-models), never a download from the engine: its libcurl
  // has no TLS on Android (deps/recipes/curl.sh); the app downloads and dtb_ai_model_install installs
  {
    const char *md = g_getenv("DTB_AI_MODELS_DIR");
    gchar *models = (md && md[0]) ? g_strdup(md) : g_build_filename(p->configdir, "ai-models", NULL);
    a[argc++] = g_strdup("--conf");
    a[argc++] = g_strdup("plugins/ai/enabled=TRUE");
    a[argc++] = g_strdup("--conf");
    a[argc++] = g_strdup_printf("plugins/ai/models_path=%s", models);
    g_free(models);
  }
#endif
  // brief P4b (speed.c): resource level, and --disable-opencl unless OpenCL is allowed
  {
    const int r = dtb__speed_options(options_json, a, &argc, 32);
    if(r != DTB_OK)
    {
      for(int i = 0; i < argc; i++) { g_free(a[i]); a[i] = NULL; }
      return r;
    }
  }
  // DTB_DT_DEBUG="perf,params": darktable's own debug output (-d perf ...),
  // for measurements only (P1c item 5)
  const char *dbg = g_getenv("DTB_DT_DEBUG");
  if(dbg)
  {
    gchar **parts = g_strsplit(dbg, ",", 6);
    for(int i = 0; parts[i] && argc < 44; i++)
    {
      a[argc++] = g_strdup("-d");
      a[argc++] = g_strdup(parts[i]);
    }
    g_strfreev(parts);
  }
  a[argc] = NULL;

  g_mkdir_with_parents(p->configdir, 0700);
  g_mkdir_with_parents(p->cachedir, 0700);
  if(p->tmpdir) g_mkdir_with_parents(p->tmpdir, 0700);
  dtb__clear_stale_lock(p->configdir);
  // brief P6e: text watermarks need fonts; the Android engine has no fontconfig configuration of its own
  dtb__fonts_setup(p->datadir, p->cachedir);

  // init_gui FALSE as darktable-cli; load_data TRUE = darktable-cli's
  // default (custom_presets), so presets and styles come from data.db
  if(dt_init(argc, a, FALSE, TRUE, NULL))
  {
    // say which step failed, so a screenshot of the app's start screen tells
    if(!darktable.db)
      return dtb__err(DTB_E_ENGINE, "dt_init failed: the database could not be opened (data.db in the configuration folder)");
    if(!dt_database_get_lock_acquired(darktable.db))
      return dtb__err(DTB_E_ENGINE, "dt_init failed: data.db is locked by another live process");
    return dtb__err(DTB_E_ENGINE, "dt_init failed after opening the database");
  }

  memset(&dtb_S, 0, sizeof(dtb_S));
  dtb__speed_after_init();
  g_init_threads = darktable.num_openmp_threads;
  g_have_init_cpus = sched_getaffinity(0, sizeof(g_init_cpus), &g_init_cpus) == 0;
  if(!g_thread_cpus) g_thread_cpus = g_array_new(FALSE, FALSE, sizeof(int));
  g_array_set_size(g_thread_cpus, 0);
  // dt_init imports darktable's shipped styles (share/darktable/styles) from
  // the folder it finds next to its executable (dt_loc_get_sharedir), which
  // in the app's process is not darktable's; the bridge imports them from
  // the data folder it was given, as desktop and darktable-cli do on start
  // (dt_import_default_styles: styles whose name exists are left alone)
  {
    const double t0 = dtb__t();
    gchar *styledir = g_build_filename(p->datadir, "styles", NULL);
    if(g_file_test(styledir, G_FILE_TEST_IS_DIR)) dt_import_default_styles(styledir);
    g_free(styledir);
    dtb__tlog("init.default_styles", t0);
  }
  // brief P8a: the metadata editor's fields (title, description, creator, publisher, rights, notes) are read from a
  // sidecar like rating, labels and tags. With write_sidecar_files=never darktable imports a field only when its
  // "plugins/lighttable/metadata/<name>_flag" has DT_METADATA_FLAG_IMPORTED (common/metadata.c,
  // dt_metadata_set_import), and the bridge's fresh configuration has no such keys: every XMP the bridge read and
  // wrote again lost those fields. Desktop darktable sets the flag by default (_set_default_import_flag).
  for(GList *m = dt_metadata_get_list(); m; m = g_list_next(m))
  {
    const dt_metadata_t *md = (const dt_metadata_t *)m->data;
    if(md->internal) continue;
    gchar *key = g_strdup_printf("plugins/lighttable/metadata/%s_flag", dt_metadata_get_tag_subkey(md->tagname));
    dt_conf_set_int(key, dt_conf_get_int(key) | DT_METADATA_FLAG_IMPORTED);
    g_free(key);
  }
  dtb__times_install();
  dtb_inited = TRUE;
  dtb__clipboard_init();
  return DTB_OK;
}

void dtb_shutdown(void)
{
  if(!dtb_inited) return;
  if(dtb_S.open) dtb_close();
  dtb__ai_jobs_shutdown();  // brief P10b: the AI thread stops before darktable does
  dtb__clipboard_drop();
  dt_cleanup();
  dtb_inited = FALSE;
  for(int i = 0; g_argv_store[i]; i++)
  {
    g_free(g_argv_store[i]);
    g_argv_store[i] = NULL;
  }
}

/* ------------------------------------------------------------------ */
/* engine information                                                 */

/* count lib*.so files in <moduledir>/<subdir>; adds names (without "lib" and
 * ".so") to *names when names is not NULL */
static int _count_plugin_files(const char *subdir, GList **names)
{
  gchar *dir = g_build_filename(darktable.plugindir, subdir, NULL);
  GDir *d = g_dir_open(dir, 0, NULL);
  g_free(dir);
  if(!d) return 0;
  int n = 0;
  const gchar *f;
  while((f = g_dir_read_name(d)))
  {
    if(!g_str_has_prefix(f, "lib") || !g_str_has_suffix(f, ".so")) continue;
    n++;
    if(names) *names = g_list_prepend(*names, g_strndup(f + 3, strlen(f) - 6));
  }
  g_dir_close(d);
  return n;
}

typedef const char *(*_plugin_name_f)(const void *);
static const char *_iop_name(const void *m) { return ((const dt_iop_module_so_t *)m)->op; }
static const char *_format_name(const void *m)
{
  return ((const dt_imageio_module_format_t *)m)->plugin_name;
}
static const char *_storage_name(const void *m)
{
  return ((const dt_imageio_module_storage_t *)m)->plugin_name;
}

/* one "kind" object; adds its missing files to *missing as "<kind>/<name>" */
static void _plugins_kind(JsonBuilder *b, const char *kind, const char *subdir, GList *loaded,
                          _plugin_name_f name, int *files_total, int *loaded_total,
                          GList **missing)
{
  GList *files = NULL;
  const int nfiles = _count_plugin_files(subdir, &files);
  files = g_list_sort(files, (GCompareFunc)g_strcmp0);
  json_builder_set_member_name(b, kind);
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "files");
  json_builder_add_int_value(b, nfiles);
  json_builder_set_member_name(b, "loaded");
  json_builder_add_int_value(b, g_list_length(loaded));
  json_builder_set_member_name(b, "not_loaded");
  json_builder_begin_array(b);
  for(GList *f = files; f; f = g_list_next(f))
  {
    gboolean found = FALSE;
    for(GList *l = loaded; l && !found; l = g_list_next(l))
      found = !g_strcmp0(name(l->data), f->data);
    if(!found)
    {
      json_builder_add_string_value(b, f->data);
      *missing = g_list_append(*missing, g_strdup_printf("%s/%s", kind, (char *)f->data));
    }
  }
  json_builder_end_array(b);
  json_builder_end_object(b);
  *files_total += nfiles;
  *loaded_total += g_list_length(loaded);
  g_list_free_full(files, g_free);
}

int dtb_engine_info(char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "no result pointer");
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "darktable_version");
  json_builder_add_string_value(b, darktable_package_version);
  json_builder_set_member_name(b, "api_version");
  json_builder_add_int_value(b, DTB_API_VERSION);
  json_builder_set_member_name(b, "threads");
  json_builder_add_int_value(b, darktable.num_openmp_threads);
  json_builder_set_member_name(b, "threads_max");
  json_builder_add_int_value(b, g_init_threads);
  json_builder_set_member_name(b, "thread_cpus");
  json_builder_begin_array(b);
  for(guint i = 0; g_thread_cpus && i < g_thread_cpus->len; i++)
    json_builder_add_int_value(b, g_array_index(g_thread_cpus, int, i));
  json_builder_end_array(b);
  json_builder_set_member_name(b, "cpus_allowed");
  json_builder_begin_array(b);
  {
    cpu_set_t allowed;
    if(_allowed_now(&allowed))
      for(int c = 0; c < CPU_SETSIZE; c++)
        if(CPU_ISSET(c, &allowed)) json_builder_add_int_value(b, c);
  }
  json_builder_end_array(b);
  json_builder_set_member_name(b, "cpus_configured");
  json_builder_add_int_value(b, (int)sysconf(_SC_NPROCESSORS_CONF));

  json_builder_set_member_name(b, "plugins");
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "moduledir");
  json_builder_add_string_value(b, darktable.plugindir);
  int files = 0, loaded = 0;
  GList *missing = NULL;
  // dt_iop_load_modules_so: <moduledir>/plugins;
  // dt_imageio_load_modules_format/_storage: plugins/imageio/format, /storage
  _plugins_kind(b, "iop", "plugins", darktable.iop, _iop_name, &files, &loaded, &missing);
  _plugins_kind(b, "format", "plugins/imageio/format", darktable.imageio->plugins_format,
                _format_name, &files, &loaded, &missing);
  _plugins_kind(b, "storage", "plugins/imageio/storage", darktable.imageio->plugins_storage,
                _storage_name, &files, &loaded, &missing);
  json_builder_set_member_name(b, "files");
  json_builder_add_int_value(b, files);
  json_builder_set_member_name(b, "loaded");
  json_builder_add_int_value(b, loaded);
  json_builder_set_member_name(b, "missing");
  json_builder_begin_array(b);
  for(GList *m = missing; m; m = g_list_next(m)) json_builder_add_string_value(b, m->data);
  json_builder_end_array(b);
  g_list_free_full(missing, g_free);
  json_builder_set_member_name(b, "gui_only");
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "views");
  json_builder_add_int_value(b, _count_plugin_files("views", NULL));
  json_builder_set_member_name(b, "lighttable");
  json_builder_add_int_value(b, _count_plugin_files("plugins/lighttable", NULL));
  json_builder_end_object(b);
  json_builder_end_object(b);

  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

/* ------------------------------------------------------------------ */
/* threads                                                            */

int dtb_set_threads(int n)
{
  NEED_INIT();
  // as dt_init's --threads (common/darktable.c), but capped at the start-up
  // count: some per-thread buffers are sized from it (dt_get_num_threads)
  darktable.num_openmp_threads = n <= 0 ? g_init_threads : CLAMP(n, 1, g_init_threads);
  return DTB_OK;
}

/* apply a CPU set to the calling thread and to every OpenMP worker. libgomp
 * (Linux) and the NDK's libomp (Android) keep a pool of worker threads; a
 * parallel region as large as the start-up thread count runs on all of
 * them, and each sets the affinity of its own thread. Threads created later
 * by the engine thread inherit its set. */
static int _apply_cpus(const cpu_set_t *set)
{
  if(sched_setaffinity(0, sizeof(*set), set) != 0)
    return dtb__err(DTB_E_ARG, "sched_setaffinity failed for the engine thread");
  int failed = 0;
#ifdef _OPENMP
#pragma omp parallel num_threads(g_init_threads) reduction(+ : failed)
  {
    if(sched_setaffinity(0, sizeof(*set), set) != 0) failed++;
  }
#endif
  if(failed) return dtb__err(DTB_E_ENGINE, "sched_setaffinity failed on %d worker threads", failed);
  return DTB_OK;
}

/* The CPUs the process may use now (P2g report section 5, points 1 and 2).
 * The engine thread's own mask is the pinning once pinned, and the start-up
 * set is stale when the system moved the process to another cpuset (Android
 * moves an app between its background and foreground cpusets). The process's
 * cpuset is read from the cgroup files (Android: /dev/cpuset/<group>/cpus;
 * cgroup v2: cpuset.cpus.effective); without them, the main thread's mask
 * (sched_getaffinity(getpid())), which the bridge never pins unless the
 * engine thread is the main thread, in which case the start-up set is used. */
static gboolean _parse_cpu_list(const char *text, cpu_set_t *set)
{
  CPU_ZERO(set);
  if(!text) return FALSE;
  gchar **parts = g_strsplit(g_strstrip((gchar *)text), ",", -1);
  int n = 0;
  for(int i = 0; parts[i]; i++)
  {
    int a = -1, b = -1;
    if(sscanf(parts[i], "%d-%d", &a, &b) == 2) {}
    else if(sscanf(parts[i], "%d", &a) == 1) b = a;
    else continue;
    for(int c = a; c <= b && c >= 0 && c < CPU_SETSIZE; c++)
    {
      CPU_SET(c, set);
      n++;
    }
  }
  g_strfreev(parts);
  return n > 0;
}

static gboolean _cgroup_cpus(cpu_set_t *set)
{
  gchar *cg = NULL;
  if(!g_file_get_contents("/proc/self/cpuset", &cg, NULL, NULL)) return FALSE;
  g_strstrip(cg);
  const char *roots[] = { "/dev/cpuset", "/sys/fs/cgroup/cpuset", "/sys/fs/cgroup" };
  const char *files[] = { "cpus", "cpuset.cpus.effective", "cpuset.effective_cpus", "cpuset.cpus" };
  gboolean ok = FALSE;
  for(size_t r = 0; r < G_N_ELEMENTS(roots) && !ok; r++)
    for(size_t f = 0; f < G_N_ELEMENTS(files) && !ok; f++)
    {
      gchar *path = g_strdup_printf("%s%s/%s", roots[r], cg, files[f]);
      gchar *text = NULL;
      if(g_file_get_contents(path, &text, NULL, NULL)) ok = _parse_cpu_list(text, set);
      g_free(text);
      g_free(path);
    }
  g_free(cg);
  return ok;
}

static gboolean _allowed_now(cpu_set_t *set)
{
  cpu_set_t mask;
  CPU_ZERO(&mask);
  gboolean have_mask = FALSE;
  const gboolean engine_is_main = (pid_t)syscall(SYS_gettid) == getpid();
  if(!(engine_is_main && g_thread_cpus && g_thread_cpus->len))
    have_mask = sched_getaffinity(getpid(), sizeof(mask), &mask) == 0;
  else if(g_have_init_cpus)
  {
    mask = g_init_cpus;
    have_mask = TRUE;
  }
  cpu_set_t cg;
  const gboolean have_cg = _cgroup_cpus(&cg);
  if(have_cg && have_mask)
  {
    // a CPU outside the cpuset cannot be used whatever the mask says, and
    // one outside the main thread's mask was excluded by the process
    cpu_set_t both;
    CPU_AND(&both, &cg, &mask);
    if(CPU_COUNT(&both) > 0)
    {
      *set = both;
      return TRUE;
    }
    *set = cg;
    return TRUE;
  }
  if(have_cg) { *set = cg; return TRUE; }
  if(have_mask) { *set = mask; return TRUE; }
  return FALSE;
}

int dtb_set_thread_cpus(const int *cpu_ids, int n)
{
  NEED_INIT();
  if(n < 0 || (n > 0 && !cpu_ids)) return dtb__err(DTB_E_ARG, "bad CPU list");
  cpu_set_t allowed;
  if(!_allowed_now(&allowed)) return dtb__err(DTB_E_ENGINE, "the process's CPU set is unknown");
  cpu_set_t set;
  if(n == 0)
    set = allowed;  // unpinned: everything the process may use now
  else
  {
    CPU_ZERO(&set);
    int refused = -1;
    for(int i = 0; i < n; i++)
    {
      const int c = cpu_ids[i];
      if(c < 0 || c >= CPU_SETSIZE) return dtb__err(DTB_E_ARG, "CPU %d does not exist", c);
      if(CPU_ISSET(c, &allowed)) CPU_SET(c, &set);
      else if(refused < 0) refused = c;
    }
    if(CPU_COUNT(&set) == 0)
      return dtb__err(DTB_E_ARG, "CPU %d is not available to this process (none of the %d CPUs given is available now)",
                      refused, n);
  }
  const int r = _apply_cpus(&set);
  if(r) return r;
  g_array_set_size(g_thread_cpus, 0);
  if(n > 0)
    for(int c = 0; c < CPU_SETSIZE; c++)
      if(CPU_ISSET(c, &set)) g_array_append_val(g_thread_cpus, c);
  return DTB_OK;
}
