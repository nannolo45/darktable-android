// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge, darktable 5.8 parity: color mapping's panel (src/iop/colormapping.c), the part desktop computes in
 * its interface and the bridge did not have yet:
 *
 *   colormapping  acquire {which: "source"|"target"} [M]
 *                         acquire_source_button_pressed / acquire_target_button_pressed, then process_clusters on
 *                         the module's input in the preview pipe (desktop: g->buffer saved by process() on the
 *                         preview pipe with ACQUIRE set): L histogram (capture_histogram, invert_histogram for the
 *                         source) and n colour clusters (kmeans) written into the parameters; one history item.
 *                         A source also becomes the "flowback": desktop keeps it in /tmp/dt_colormapping_loaded
 *                         and reload_defaults makes it the module's default source on the next image. The bridge
 *                         keeps it in <configdir>/colormapping_flowback (same struct, same bytes).
 *                         Acquiring a target while the module has no source takes the flowback as source (and its
 *                         number of clusters), as the defaults desktop's reload_defaults sets would have it.
 *   colormapping  clusters -> {n, flag, source: {mean, var, weight, grid} | null, target: ... | null,
 *                         source_remembered: bool}
 *                         what cluster_preview_draw paints: per cluster a 3x3 grid of colours, Lab with L 53.39
 *                         and a/b = mean + {-1,0,1} * std deviation, through desktop's Lab -> sRGB lcms transform
 *                         (gui_init's g->xform); grid[cluster][row*3+col] as "#rrggbb", row = b step, col = a step.
 *                         With no source in the parameters the flowback is shown (source_remembered true), as
 *                         desktop's default parameters would show it. Writes nothing.
 *   colormapping  set_clusters {n} [M]
 *                         the "number of clusters" slider with gui_changed: a change of n clears source and target
 *                         and sets the flag to NEUTRAL; one history item.
 *
 * Code marked "copied verbatim" is the text of the pinned darktable source, unchanged; "adapted" says what changed.
 * Engine test C91 (dtb_test_colormapping.c) checks the actions on a real photo.
 */
#include "dtb_internal.h"

#include "common/colorspaces.h"
#include "common/file_location.h"
#include "common/imagebuf.h"
#include "common/points.h"

#include <lcms2.h>

/* ---- copied verbatim from src/iop/colormapping.c ---- */
#define HISTN (1 << 11)
#define MAXN 5

typedef float float2[2];

typedef enum dt_iop_colormapping_flags_t
{
  NEUTRAL = 0,
  HAS_SOURCE = 1 << 0,
  HAS_TARGET = 1 << 1,
  HAS_SOURCE_TARGET = HAS_SOURCE | HAS_TARGET,
  ACQUIRE = 1 << 2,
  GET_SOURCE = 1 << 3,
  GET_TARGET = 1 << 4
} dt_iop_colormapping_flags_t;

typedef struct dt_iop_colormapping_flowback_t
{
  float hist[HISTN];
  // n-means (max 5?) with mean/variance
  float2 mean[MAXN];
  float2 var[MAXN];
  float weight[MAXN];
  // number of gaussians used.
  int n; // $MIN: 1 $MAX: 5 $DEFAULT: 1 $DESCRIPTION: "number of clusters"
} dt_iop_colormapping_flowback_t;

typedef struct dt_iop_colormapping_params_t
{
  dt_iop_colormapping_flags_t flag; // $DEFAULT: NEUTRAL
  // number of gaussians used.
  int n; // $MIN: 1 $MAX: 5 $DEFAULT: 3 $DESCRIPTION: "number of clusters"

  // relative importance of color dominance vs. color proximity
  float dominance; // $MIN: 0.0 $MAX: 100.0 $DEFAULT: 100.0 $DESCRIPTION: "color dominance"

  // level of histogram equalization
  float equalization; // $MIN: 0.0 $MAX: 100.0 $DEFAULT: 50.0 $DESCRIPTION: "histogram equalization"

  // hist matching table for source image
  float source_ihist[HISTN];
  // n-means (max 5) with mean/variance for source image
  float2 source_mean[MAXN];
  float2 source_var[MAXN];
  float source_weight[MAXN];

  // hist matching table for destination image
  int target_hist[HISTN];
  // n-means (max 5) with mean/variance for source image
  float2 target_mean[MAXN];
  float2 target_var[MAXN];
  float target_weight[MAXN];
} dt_iop_colormapping_params_t;

static void capture_histogram(const float *col, const int width, const int height, int *hist)
{
  // build separate histogram
  memset(hist, 0, sizeof(int) * HISTN);
  for(int k = 0; k < height; k++)
    for(int i = 0; i < width; i++)
    {
      const int bin = CLAMP(HISTN * col[4 * (k * width + i) + 0] / 100.0, 0, HISTN - 1);
      hist[bin]++;
    }

  // accumulated start distribution of G1 G2
  for(int k = 1; k < HISTN; k++) hist[k] += hist[k - 1];
  for(int k = 0; k < HISTN; k++)
    hist[k] = (int)CLAMP(hist[k] * (HISTN / (float)hist[HISTN - 1]), 0, HISTN - 1);
}

static void invert_histogram(const int *hist, float *inv_hist)
{
// invert non-normalised accumulated hist
  int last = 31;
  for(int i = 0; i <= last; i++) inv_hist[i] = 100.0f * i / (float)HISTN;
  for(int i = last + 1; i < HISTN; i++)
    for(int k = last; k < HISTN; k++)
      if(hist[k] >= i)
      {
        last = k;
        inv_hist[i] = 100.0f * k / (float)HISTN;
        break;
      }
}

static int get_cluster(const float *col, const int n, float2 *mean)
{
  float mdist = FLT_MAX;
  int cluster = 0;
  for(int k = 0; k < n; k++)
  {
    const float dist = (col[1] - mean[k][0]) * (col[1] - mean[k][0])
                       + (col[2] - mean[k][1]) * (col[2] - mean[k][1]);
    if(dist < mdist)
    {
      mdist = dist;
      cluster = k;
    }
  }
  return cluster;
}
/* ---- end of copy ---- */

/* colormapping.c kmeans, adapted: the per-thread sums of the OpenMP loop are one sum here (the bridge's actions run
 * on one thread; the same counts, the float sums can differ in the last bits); everything else as upstream */
static void kmeans(const float *col, const int width, const int height, const int n, float2 *mean_out,
                   float2 *var_out, float *weight_out)
{
  const int nit = 40; // max number of iterations

  float2 *const mean = malloc(sizeof(float2) * n);
  float2 *const var = malloc(sizeof(float2) * n);
  int *const cnt = malloc(sizeof(int) * n);
  int count;

  float a_min = FLT_MAX, b_min = FLT_MAX, a_max = -FLT_MAX, b_max = -FLT_MAX;

  const size_t npixels = (size_t)height * width;
  // find the extremes of a/b color channels
  for(size_t k = 0; k < npixels; k++)
  {
    const float a = col[4 * k + 1];
    const float b = col[4 * k + 2];
    a_min = fminf(a, a_min);
    a_max = fmaxf(a, a_max);
    b_min = fminf(b, b_min);
    b_max = fmaxf(b, b_max);
  }

  // init n clusters for a, b channels at random
  for(int k = 0; k < n; k++)
  {
    mean_out[k][0] = 0.9f * (a_min + (a_max - a_min) * dt_points_get());
    mean_out[k][1] = 0.9f * (b_min + (b_max - b_min) * dt_points_get());
    var_out[k][0] = var_out[k][1] = weight_out[k] = 0.0f;
    mean[k][0] = mean[k][1] = var[k][0] = var[k][1] = 0.0f;
  }
  for(int it = 0; it < nit; it++)
  {
    for(int clus = 0; clus < n; clus++)
    {
      cnt[clus] = 0;
      mean[clus][0] = mean[clus][1] = 0.0f;
      var[clus][0] = var[clus][1] = 0.0f;
    }
    for(size_t k = 0; k < npixels; k++)
    {
      const float *Lab = col + 4 * k;
      const int c = get_cluster(Lab, n, mean_out);
      cnt[c]++;
      // update mean, var
      var[c][0] += Lab[1] * Lab[1];
      var[c][1] += Lab[2] * Lab[2];
      mean[c][0] += Lab[1];
      mean[c][1] += Lab[2];
    }
    // swap old/new means
    for(int k = 0; k < n; k++)
    {
      if(cnt[k] == 0) continue;
      mean_out[k][0] = mean[k][0] / cnt[k];
      mean_out[k][1] = mean[k][1] / cnt[k];
      var_out[k][0] = var[k][0] / cnt[k] - mean_out[k][0] * mean_out[k][0];
      var_out[k][1] = var[k][1] / cnt[k] - mean_out[k][1] * mean_out[k][1];
      mean[k][0] = mean[k][1] = var[k][0] = var[k][1] = 0.0f;
    }

    // determine weight of clusters
    count = 0;
    for(int k = 0; k < n; k++) count += cnt[k];
    for(int k = 0; k < n; k++) weight_out[k] = (count > 0) ? (float)cnt[k] / count : 0.0f;
  }

  free(cnt);
  free(var);
  free(mean);

  for(int k = 0; k < n; k++)
  {
    // "eliminate" clusters with a variance of zero
    if(var_out[k][0] == 0.0f || var_out[k][1] == 0.0f)
      mean_out[k][0] = mean_out[k][1] = var_out[k][0] = var_out[k][1] = weight_out[k] = 0;

    // we actually want the std deviation.
    var_out[k][0] = sqrtf(var_out[k][0]);
    var_out[k][1] = sqrtf(var_out[k][1]);
  }

  // simple bubblesort of clusters in order of ascending weight: just a convenience for the user to keep
  // cluster display a bit more consistent in GUI
  for(int i = 0; i < n - 1; i++)
  {
    for(int j = 0; j < n - 1 - i; j++)
    {
      if(weight_out[j] > weight_out[j + 1])
      {
        float2 temp_mean = { mean_out[j + 1][0], mean_out[j + 1][1] };
        float2 temp_var = { var_out[j + 1][0], var_out[j + 1][1] };
        float temp_weight = weight_out[j + 1];

        mean_out[j + 1][0] = mean_out[j][0];
        mean_out[j + 1][1] = mean_out[j][1];
        var_out[j + 1][0] = var_out[j][0];
        var_out[j + 1][1] = var_out[j][1];
        weight_out[j + 1] = weight_out[j];

        mean_out[j][0] = temp_mean[0];
        mean_out[j][1] = temp_mean[1];
        var_out[j][0] = temp_var[0];
        var_out[j][1] = temp_var[1];
        weight_out[j] = temp_weight;
      }
    }
  }
}

/* ------------------------------------------------------------------ */
/* the flowback (desktop: g->flowback and /tmp/dt_colormapping_loaded) */

static dt_iop_colormapping_flowback_t _flowback;
static int _flowback_state = 0; // 0 not read yet, 1 none, 2 set

static void _flowback_path(char *path, size_t size)
{
  char configdir[PATH_MAX] = { 0 };
  dt_loc_get_user_config_dir(configdir, sizeof(configdir));
  g_snprintf(path, size, "%s/colormapping_flowback", configdir);
}

/* gui_init: fread of the file; a short or missing file leaves no flowback */
static gboolean _flowback_get(void)
{
  if(_flowback_state == 0)
  {
    _flowback_state = 1;
    char path[PATH_MAX];
    _flowback_path(path, sizeof(path));
    FILE *f = g_fopen(path, "rb");
    if(f)
    {
      if(fread(&_flowback, sizeof(_flowback), 1, f) > 0 && _flowback.n >= 1 && _flowback.n <= MAXN)
        _flowback_state = 2;
      fclose(f);
    }
  }
  return _flowback_state == 2;
}

/* process_clusters' new_source_clusters block */
static void _flowback_set(const dt_iop_colormapping_params_t *p)
{
  memcpy(_flowback.hist, p->source_ihist, sizeof(float) * HISTN);
  memcpy(_flowback.mean, p->source_mean, sizeof(float) * MAXN * 2);
  memcpy(_flowback.var, p->source_var, sizeof(float) * MAXN * 2);
  memcpy(_flowback.weight, p->source_weight, sizeof(float) * MAXN);
  _flowback.n = p->n;
  _flowback_state = 2;
  char path[PATH_MAX];
  _flowback_path(path, sizeof(path));
  FILE *f = g_fopen(path, "wb");
  if(f)
  {
    if(fwrite(&_flowback, sizeof(_flowback), 1, f) < 1)
      dt_print(DT_DEBUG_ALWAYS, "[colormapping] could not write flowback file %s", path);
    fclose(f);
  }
}

/* reload_defaults' copy of the flowback into the parameters */
static void _flowback_into(dt_iop_colormapping_params_t *d)
{
  memcpy(d->source_ihist, _flowback.hist, sizeof(float) * HISTN);
  memcpy(d->source_mean, _flowback.mean, sizeof(float) * MAXN * 2);
  memcpy(d->source_var, _flowback.var, sizeof(float) * MAXN * 2);
  memcpy(d->source_weight, _flowback.weight, sizeof(float) * MAXN);
  d->n = _flowback.n;
  d->flag |= HAS_SOURCE;
}

/* ------------------------------------------------------------------ */

static void _commit(dt_iop_module_t *m, const void *params)
{
  dtb__change_begin(DTB_CHANGE_OTHER, m);
  memcpy(m->params, params, m->params_size);
  dtb__history_add(m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, m);
}

static void _switch_on(dt_iop_module_t *m)
{
  if(m->enabled) return;
  dtb__change_begin(DTB_CHANGE_OTHER, m);
  dtb__history_add(m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, m);
}

typedef struct _capture_t
{
  float *buffer;
  int width, height;
} _capture_t;

/* process(): the copy of the preview pipe's input buffer (g->buffer) */
static void _capture_fn(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in,
                        const dt_iop_roi_t *roi_in, void *user)
{
  (void)self;
  _capture_t *c = user;
  if(piece->colors != 4) return;
  const int width = roi_in->width, height = roi_in->height;
  if(c->buffer) dt_free_align(c->buffer);
  c->buffer = dt_iop_image_alloc(width, height, 4);
  c->width = width;
  c->height = height;
  if(c->buffer) dt_iop_image_copy_by_size(c->buffer, in, width, height, 4);
}

static void _emit_side(JsonBuilder *b, cmsHTRANSFORM xform, const int n, float2 *mean, float2 *var, float *weight)
{
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "mean");
  json_builder_begin_array(b);
  for(int k = 0; k < n; k++)
  {
    json_builder_begin_array(b);
    json_builder_add_double_value(b, mean[k][0]);
    json_builder_add_double_value(b, mean[k][1]);
    json_builder_end_array(b);
  }
  json_builder_end_array(b);
  json_builder_set_member_name(b, "var");
  json_builder_begin_array(b);
  for(int k = 0; k < n; k++)
  {
    json_builder_begin_array(b);
    json_builder_add_double_value(b, var[k][0]);
    json_builder_add_double_value(b, var[k][1]);
    json_builder_end_array(b);
  }
  json_builder_end_array(b);
  json_builder_set_member_name(b, "weight");
  json_builder_begin_array(b);
  for(int k = 0; k < n; k++) json_builder_add_double_value(b, weight[k]);
  json_builder_end_array(b);
  // cluster_preview_draw's 3x3 grid per cluster
  json_builder_set_member_name(b, "grid");
  json_builder_begin_array(b);
  for(int cl = 0; cl < n; cl++)
  {
    json_builder_begin_array(b);
    for(int j = -1; j <= 1; j++)
      for(int i = -1; i <= 1; i++)
      {
        double rgb[3] = { 0.5, 0.5, 0.5 };
        cmsCIELab Lab;
        Lab.L = 53.390011;
        Lab.a = (mean[cl][0] + i * var[cl][0]);
        Lab.b = (mean[cl][1] + j * var[cl][1]);
        if(xform) cmsDoTransform(xform, &Lab, rgb, 1);
        char hex[8];
        g_snprintf(hex, sizeof(hex), "#%02x%02x%02x", (int)lround(CLAMP(rgb[0], 0.0, 1.0) * 255.0),
                   (int)lround(CLAMP(rgb[1], 0.0, 1.0) * 255.0), (int)lround(CLAMP(rgb[2], 0.0, 1.0) * 255.0));
        json_builder_add_string_value(b, hex);
      }
    json_builder_end_array(b);
  }
  json_builder_end_array(b);
  json_builder_end_object(b);
}

static int _clusters_json(dt_iop_module_t *m, const dt_iop_colormapping_params_t *p, char **res)
{
  // gui_init's transform
  static cmsHTRANSFORM xform = NULL;
  if(!xform)
  {
    cmsHPROFILE hsRGB = dt_colorspaces_get_profile(DT_COLORSPACE_SRGB, "", DT_PROFILE_DIRECTION_IN)->profile;
    cmsHPROFILE hLab = dt_colorspaces_get_profile(DT_COLORSPACE_LAB, "", DT_PROFILE_DIRECTION_ANY)->profile;
    xform = cmsCreateTransform(hLab, TYPE_Lab_DBL, hsRGB, TYPE_RGB_DBL, INTENT_PERCEPTUAL, 0);
  }
  (void)m;
  dt_iop_colormapping_params_t shown = *p;
  gboolean remembered = FALSE;
  if(!(shown.flag & HAS_SOURCE) && !(shown.flag & HAS_TARGET) && _flowback_get())
  {
    // desktop's defaults (reload_defaults) carry the flowback: what a fresh module shows
    _flowback_into(&shown);
    remembered = TRUE;
  }
  const int n = CLAMP(shown.n, 0, MAXN);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "n");
  json_builder_add_int_value(b, shown.n);
  json_builder_set_member_name(b, "flag");
  json_builder_add_int_value(b, (int)shown.flag);
  json_builder_set_member_name(b, "source");
  if(shown.flag & HAS_SOURCE)
    _emit_side(b, xform, n, shown.source_mean, shown.source_var, shown.source_weight);
  else
    json_builder_add_null_value(b);
  json_builder_set_member_name(b, "target");
  if(shown.flag & HAS_TARGET)
    _emit_side(b, xform, n, shown.target_mean, shown.target_var, shown.target_weight);
  else
    json_builder_add_null_value(b);
  json_builder_set_member_name(b, "source_remembered");
  json_builder_add_boolean_value(b, remembered);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

static int _act_acquire(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  const char *which = (a && json_object_has_member(a, "which")) ? json_object_get_string_member(a, "which") : NULL;
  const gboolean source = which && !strcmp(which, "source");
  if(!which || (!source && strcmp(which, "target"))) return dtb__err(DTB_E_ARG, "which: source or target");

  // the button press switches the module on (dt_dev_add_history_item(..., TRUE)); process() then runs on the
  // preview pipe with ACQUIRE set and saves its input
  _switch_on(m);
  _capture_t cap = { 0 };
  int r = dtb__module_input(m, _capture_fn, &cap);
  if(r) { if(cap.buffer) dt_free_align(cap.buffer); return r; }
  if(!cap.buffer) return dtb__err(DTB_E_ENGINE, "colormapping did not run");

  dt_iop_colormapping_params_t *p = dtb__memdup(m->params, m->params_size);
  // a fresh module on desktop starts from the flowback (reload_defaults): acquiring a target then keeps it
  if(!source && !(p->flag & HAS_SOURCE) && _flowback_get()) _flowback_into(p);
  // process_clusters: kmeans() writes n clusters into the fixed MAXN arrays
  if(p->n < 1 || p->n > MAXN)
  {
    dt_free_align(cap.buffer);
    g_free(p);
    return dtb__err(DTB_E_RANGE, "number of clusters %d outside 1..%d", p->n, MAXN);
  }
  if(source)
  {
    int hist[HISTN];
    // get histogram of L
    capture_histogram(cap.buffer, cap.width, cap.height, hist);
    // invert histogram
    invert_histogram(hist, p->source_ihist);
    // get n color clusters
    kmeans(cap.buffer, cap.width, cap.height, p->n, p->source_mean, p->source_var, p->source_weight);
    p->flag |= HAS_SOURCE;
  }
  else
  {
    // get histogram of L
    capture_histogram(cap.buffer, cap.width, cap.height, p->target_hist);
    // get n color clusters
    kmeans(cap.buffer, cap.width, cap.height, p->n, p->target_mean, p->target_var, p->target_weight);
    p->flag |= HAS_TARGET;
  }
  dt_free_align(cap.buffer);
  p->flag &= ~(GET_TARGET | GET_SOURCE | ACQUIRE);
  if(source) _flowback_set(p);
  _commit(m, p);
  r = _clusters_json(m, p, res);
  g_free(p);
  return r;
}

static int _act_set_clusters(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  if(!a || !json_object_has_member(a, "n")) return dtb__err(DTB_E_ARG, "n is missing");
  const double v = json_object_get_double_member(a, "n");
  const int n = (int)lround(v);
  if(n < 1 || n > MAXN) return dtb__err(DTB_E_RANGE, "number of clusters %d outside 1..%d", n, MAXN);
  dt_iop_colormapping_params_t *p = dtb__memdup(m->params, m->params_size);
  if(p->n != n)
  {
    p->n = n;
    // gui_changed: only reset source/target when changing number of clusters
    memset(p->source_ihist, 0, sizeof(float) * HISTN);
    memset(p->source_mean, 0, sizeof(float) * MAXN * 2);
    memset(p->source_var, 0, sizeof(float) * MAXN * 2);
    memset(p->source_weight, 0, sizeof(float) * MAXN);
    memset(p->target_hist, 0, sizeof(int) * HISTN);
    memset(p->target_mean, 0, sizeof(float) * MAXN * 2);
    memset(p->target_var, 0, sizeof(float) * MAXN * 2);
    memset(p->target_weight, 0, sizeof(float) * MAXN);
    p->flag = NEUTRAL;
    _commit(m, p);
  }
  const int r = _clusters_json(m, p, res);
  g_free(p);
  return r;
}

/* 1 = no such action here */
int dtb__module_action_dt58(dt_iop_module_t *m, const char *action, JsonObject *args, char **result)
{
  if(!dt_iop_module_is(m, "colormapping")) return 1;
  if(m->params_size != sizeof(dt_iop_colormapping_params_t))
    return dtb__err(DTB_E_ENGINE, "colormapping parameters are %d bytes, not %d (upstream changed?)",
                    m->params_size, (int)sizeof(dt_iop_colormapping_params_t));
  if(!strcmp(action, "acquire")) return _act_acquire(m, args, result);
  if(!strcmp(action, "clusters")) return _clusters_json(m, (const dt_iop_colormapping_params_t *)m->params, result);
  if(!strcmp(action, "set_clusters")) return _act_set_clusters(m, args, result);
  return 1;
}
