// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge, brief P9c (docs/briefs/P9c-graph-histograms-pickers.md): what the tone equalizer's graph shows
 * behind its curve on desktop and its two "auto-adjust" quad buttons:
 *
 *   toneequal  mask_histogram        the histogram of the module's luminance mask, as desktop draws it behind the
 *                                    advanced tab's graph: toneequal.c compute_luminance_mask on the module's input
 *                                    (desktop caches that mask from the preview pipe, toneeq_process), then
 *                                    compute_log_histogram_and_stats (256 bins over [-8, 0] EV, the 5 % and 95 %
 *                                    "deciles" from the extended [-10, +6] EV histogram). Nothing is written.
 *   toneequal  auto {which}          which = "exposure": auto_adjust_exposure_boost, "contrast":
 *                                    auto_adjust_contrast_boost (the wand quads of "mask exposure compensation" and
 *                                    "mask contrast compensation"), on the same histogram; one history item. As on
 *                                    desktop, a module that is off is switched on and nothing else is done.
 *
 * Code marked "copied verbatim" is the text of the pinned darktable source, unchanged. The structs must stay those
 * of the pinned toneequal.c: piece->data is the module's own dt_iop_toneequalizer_data_t.
 */
#include "dtb_internal.h"

#include "control/control.h" // dt_control_log, used by the guided filters
#include "common/eigf.h"
#include "common/fast_guided_filter.h"
#include "common/luminance_mask.h"

#include <math.h>
#include <string.h>

/* ---- copied verbatim from src/iop/toneequal.c ---- */
#define UI_SAMPLES 256 // 128 is a bit small for 4K resolution
#define CONTRAST_FULCRUM exp2f(-4.0f)
#define MIN_FLOAT exp2f(-16.0f)

/**
 * Build the exposures octaves :
 * band-pass filters with gaussian windows spaced by 1 EV
**/
#define CHANNELS 9
#define PIXEL_CHAN 8
#define LUT_RESOLUTION 10000

typedef enum dt_iop_toneequalizer_filter_t
{
  DT_TONEEQ_NONE = 0,   // $DESCRIPTION: "no"
  DT_TONEEQ_AVG_GUIDED, // $DESCRIPTION: "averaged guided filter"
  DT_TONEEQ_GUIDED,     // $DESCRIPTION: "guided filter"
  DT_TONEEQ_AVG_EIGF,   // $DESCRIPTION: "averaged EIGF"
  DT_TONEEQ_EIGF        // $DESCRIPTION: "EIGF"
} dt_iop_toneequalizer_filter_t;

typedef struct dt_iop_toneequalizer_data_t
{
  float factors[PIXEL_CHAN] DT_ALIGNED_ARRAY;
  float correction_lut[PIXEL_CHAN * LUT_RESOLUTION + 1] DT_ALIGNED_ARRAY;
  float blending, feathering, contrast_boost, exposure_boost, quantization, smoothing;
  float scale;
  int radius;
  int iterations;
  dt_iop_luminance_mask_method_t method;
  dt_iop_toneequalizer_filter_t details;
} dt_iop_toneequalizer_data_t;

static inline void compute_luminance_mask(const float *const restrict in,
                                          float *const restrict luminance,
                                          const size_t width,
                                          const size_t height,
                                          const dt_iop_toneequalizer_data_t *const d)
{
  switch(d->details)
  {
    case(DT_TONEEQ_NONE):
    {
      // No contrast boost here
      luminance_mask(in, luminance, width, height,
                     d->method, d->exposure_boost, 0.0f, 1.0f);
      break;
    }

    case(DT_TONEEQ_AVG_GUIDED):
    {
      // Still no contrast boost
      luminance_mask(in, luminance, width, height,
                     d->method, d->exposure_boost, 0.0f, 1.0f);
      fast_surface_blur(luminance, width, height, d->radius, d->feathering, d->iterations,
                        DT_GF_BLENDING_GEOMEAN, d->scale, d->quantization,
                        exp2f(-14.0f), 4.0f);
      break;
    }

    case(DT_TONEEQ_GUIDED):
    {
      // Contrast boosting is done around the average luminance of the mask.
      // This is to make exposure corrections easier to control for users, by spreading
      // the dynamic range along all exposure channels, because guided filters
      // tend to flatten the luminance mask a lot around an average ± 2 EV
      // which makes only 2-3 channels usable.
      // we assume the distribution is centered around -4EV, e.g. the center of the nodes
      // the exposure boost should be used to make this assumption true
      luminance_mask(in, luminance, width, height, d->method, d->exposure_boost,
                     CONTRAST_FULCRUM, d->contrast_boost);
      fast_surface_blur(luminance, width, height, d->radius, d->feathering, d->iterations,
                        DT_GF_BLENDING_LINEAR, d->scale, d->quantization,
                        exp2f(-14.0f), 4.0f);
      break;
    }

    case(DT_TONEEQ_AVG_EIGF):
    {
      // Still no contrast boost
      luminance_mask(in, luminance, width, height,
                     d->method, d->exposure_boost, 0.0f, 1.0f);
      fast_eigf_surface_blur(luminance, width, height,
                             d->radius, d->feathering, d->iterations,
                             DT_GF_BLENDING_GEOMEAN, d->scale,
                             d->quantization, exp2f(-14.0f), 4.0f);
      break;
    }

    case(DT_TONEEQ_EIGF):
    {
      luminance_mask(in, luminance, width, height, d->method, d->exposure_boost,
                     CONTRAST_FULCRUM, d->contrast_boost);
      fast_eigf_surface_blur(luminance, width, height,
                             d->radius, d->feathering, d->iterations,
                             DT_GF_BLENDING_LINEAR, d->scale,
                             d->quantization, exp2f(-14.0f), 4.0f);
      break;
    }

    default:
    {
      luminance_mask(in, luminance, width, height,
                     d->method, d->exposure_boost, 0.0f, 1.0f);
      break;
    }
  }
}

static inline void compute_log_histogram_and_stats(const float *const restrict luminance,
                                                   int histogram[UI_SAMPLES],
                                                   const size_t num_elem,
                                                   int *max_histogram,
                                                   float *first_decile,
                                                   float *last_decile)
{
  // (Re)init the histogram
  memset(histogram, 0, sizeof(int) * UI_SAMPLES);

  // we first calculate an extended histogram for better accuracy
  #define TEMP_SAMPLES 2 * UI_SAMPLES
  int temp_hist[TEMP_SAMPLES];
  memset(temp_hist, 0, sizeof(int) * TEMP_SAMPLES);

  // Split exposure in bins
  DT_OMP_FOR_SIMD(reduction(+:temp_hist[:TEMP_SAMPLES]))
  for(size_t k = 0; k < num_elem; k++)
  {
    // extended histogram bins between [-10; +6] EV remapped between [0 ; 2 * UI_SAMPLES]
    const int index =
      CLAMP((int)(((log2f(luminance[k]) + 10.0f) / 16.0f) * (float)TEMP_SAMPLES),
            0, TEMP_SAMPLES - 1);
    temp_hist[index] += 1;
  }

  const int first = (int)((float)num_elem * 0.05f);
  const int last = (int)((float)num_elem * (1.0f - 0.95f));
  int population = 0;
  int first_pos = 0;
  int last_pos = 0;

  // scout the extended histogram bins looking for deciles
  // these would not be accurate with the regular histogram
  for(int k = 0; k < TEMP_SAMPLES; ++k)
  {
    const size_t prev_population = population;
    population += temp_hist[k];
    if(prev_population < first && first <= population)
    {
      first_pos = k;
      break;
    }
  }
  population = 0;
  for(int k = TEMP_SAMPLES - 1; k >= 0; --k)
  {
    const size_t prev_population = population;
    population += temp_hist[k];
    if(prev_population < last && last <= population)
    {
      last_pos = k;
      break;
    }
  }

  // Convert decile positions to exposures
  *first_decile = 16.0 * (float)first_pos / (float)(TEMP_SAMPLES - 1) - 10.0;
  *last_decile = 16.0 * (float)last_pos / (float)(TEMP_SAMPLES - 1) - 10.0;

  // remap the extended histogram into the normal one
  // bins between [-8; 0] EV remapped between [0 ; UI_SAMPLES]
  *max_histogram = 1;
  for(size_t k = 0; k < TEMP_SAMPLES; ++k)
  {
    const float EV = 16.0 * (float)k / (float)(TEMP_SAMPLES - 1) - 10.0;
    const int i =
      CLAMP((int)(((EV + 8.0f) / 8.0f) * (float)UI_SAMPLES),
            0, UI_SAMPLES - 1);
    histogram[i] += temp_hist[k];

    // store the max numbers of elements in bins for later normalization
    *max_histogram = histogram[i] > *max_histogram ? histogram[i] : *max_histogram;
  }
}
/* ---- end of copy ---- */

/* what the GUI data holds after update_histogram (g->histogram, max_histogram, the deciles, histogram_average) */
typedef struct _mask_hist_t
{
  int histogram[UI_SAMPLES];
  int max_histogram;
  float first_decile, last_decile;
  size_t pixels;
  gboolean done;
} _mask_hist_t;

/* toneeq_process's mask on the module's input, as desktop's preview pipe computes it into g->pd, then
 * update_histogram */
static void _mask_hist_fn(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in,
                          const dt_iop_roi_t *roi_in, void *user)
{
  _mask_hist_t *h = user;
  const dt_iop_toneequalizer_data_t *const d = piece->data;
  const size_t width = roi_in->width, height = roi_in->height;
  if(!d || width < 1 || height < 1 || piece->colors != 4) return;
  float *luminance = dt_alloc_align_float(width * height);
  if(!luminance) return;
  compute_luminance_mask(in, luminance, width, height, d);
  compute_log_histogram_and_stats(luminance, h->histogram, width * height, &h->max_histogram, &h->first_decile,
                                  &h->last_decile);
  dt_free_align(luminance);
  h->pixels = width * height;
  h->done = TRUE;
}

static int _mask_histogram(dt_iop_module_t *m, _mask_hist_t *h)
{
  memset(h, 0, sizeof(*h));
  const int r = dtb__module_input(m, _mask_hist_fn, h);
  if(r) return r;
  if(!h->done) return dtb__err(DTB_E_ENGINE, "tone equalizer did not run");
  return DTB_OK;
}

static float *_tq_field(dt_iop_module_t *m, void *blob, const char *path)
{
  dtb_field_ref_t r;
  if(dtb__field_resolve(m, blob, path, &r) || r.f->header.type != DT_INTROSPECTION_TYPE_FLOAT) return NULL;
  return (float *)r.p;
}

static int _tq_enum(dt_iop_module_t *m, void *blob, const char *path, int *out)
{
  dtb_field_ref_t r;
  if(dtb__field_resolve(m, blob, path, &r)) return 1;
  *out = *(const int *)r.p;
  return 0;
}

static void _hist_json(JsonBuilder *b, const _mask_hist_t *h)
{
  json_builder_set_member_name(b, "bins");
  json_builder_add_int_value(b, UI_SAMPLES);
  json_builder_set_member_name(b, "low_ev");
  json_builder_add_double_value(b, -8.0);
  json_builder_set_member_name(b, "high_ev");
  json_builder_add_double_value(b, 0.0);
  json_builder_set_member_name(b, "counts");
  json_builder_begin_array(b);
  for(int k = 0; k < UI_SAMPLES; k++) json_builder_add_int_value(b, h->histogram[k]);
  json_builder_end_array(b);
  json_builder_set_member_name(b, "max");
  json_builder_add_int_value(b, h->max_histogram);
  json_builder_set_member_name(b, "first_decile");
  json_builder_add_double_value(b, h->first_decile);
  json_builder_set_member_name(b, "last_decile");
  json_builder_add_double_value(b, h->last_decile);
  json_builder_set_member_name(b, "average");
  json_builder_add_double_value(b, (h->first_decile + h->last_decile) / 2.0f);
  json_builder_set_member_name(b, "pixels");
  json_builder_add_int_value(b, (gint64)h->pixels);
}

/* mask_histogram: nothing is written */
static int _act_mask_histogram(dt_iop_module_t *m, JsonObject *a, char **res)
{
  (void)a;
  _mask_hist_t h;
  const int r = _mask_histogram(m, &h);
  if(r) return r;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  _hist_json(b, &h);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

static void _tq_commit(dt_iop_module_t *m, const void *params)
{
  dtb__change_begin(DTB_CHANGE_OTHER, m);
  if(params) memcpy(m->params, params, m->params_size);
  dtb__history_add(m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, m);
}

/* auto {which: exposure | contrast}: auto_adjust_exposure_boost / auto_adjust_contrast_boost; one history item */
static int _act_auto(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  const char *which = a && json_object_has_member(a, "which") ? json_object_get_string_member(a, "which") : NULL;
  const gboolean exposure = which && !strcmp(which, "exposure");
  if(!which || (!exposure && strcmp(which, "contrast")))
    return dtb__err(DTB_E_ARG, "which: \"exposure\" or \"contrast\"");
  const char *path = exposure ? "exposure_boost" : "contrast_boost";
  if(!_tq_field(m, m->params, "exposure_boost") || !_tq_field(m, m->params, "contrast_boost")
     || !_tq_field(m, m->params, "feathering"))
    return dtb__err(DTB_E_ENGINE, "toneequal has no exposure_boost, contrast_boost or feathering (upstream changed?)");

  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  if(!m->enabled)
  {
    // desktop: "activate module and do nothing"
    _tq_commit(m, NULL);
    json_builder_set_member_name(b, "switched_on");
    json_builder_add_boolean_value(b, TRUE);
    json_builder_set_member_name(b, "changed");
    json_builder_add_boolean_value(b, FALSE);
  }
  else
  {
    _mask_hist_t h;
    const int r = _mask_histogram(m, &h);
    if(r)
    {
      g_object_unref(b);
      return r;
    }
    const float exposure_boost = *_tq_field(m, m->params, "exposure_boost");
    const float contrast_boost = *_tq_field(m, m->params, "contrast_boost");
    const float feathering = *_tq_field(m, m->params, "feathering");
    int details = DT_TONEEQ_EIGF;
    _tq_enum(m, m->params, "details", &details);

    /* ---- adapted from src/iop/toneequal.c auto_adjust_exposure_boost / auto_adjust_contrast_boost: p-> is the
     * fields read above, g->histogram_*_decile is the histogram just computed ---- */
    // calculate exposure correction
    const float fd_new = exp2f(h.first_decile);
    const float ld_new = exp2f(h.last_decile);
    const float e = exp2f(exposure_boost);
    float c = exp2f(contrast_boost);
    // revert current transformation
    const float fd_old = ((fd_new - CONTRAST_FULCRUM) / c + CONTRAST_FULCRUM) / e;
    const float ld_old = ((ld_new - CONTRAST_FULCRUM) / c + CONTRAST_FULCRUM) / e;

    // calculate correction
    const float s1 = CONTRAST_FULCRUM - exp2f(-7.0);
    const float s2 = exp2f(-1.0) - CONTRAST_FULCRUM;
    const float mix = fd_old * s2 +  ld_old * s1;

    float value;
    if(exposure)
      value = log2f(CONTRAST_FULCRUM * (s1 + s2) / mix);
    else
    {
      c = log2f(mix / (CONTRAST_FULCRUM * (ld_old - fd_old)) / c);

      // when adding contrast, blur filters modify the histogram in a way
      // difficult to predict here we implement a heuristic correction
      // based on a set of images and regression analysis
      if(details == DT_TONEEQ_EIGF && c > 0.0f)
      {
        const float correction = -0.0276f + 0.01823 * feathering + (0.7566f - 1.0f) * c;
        if(feathering < 5.0f)
          c += correction;
        else if(feathering < 10.0f)
          c += correction * (2.0f - feathering / 5.0f);
      }
      else if(details == DT_TONEEQ_GUIDED && c > 0.0f)
          c = 0.0235f + 1.1225f * c;

      value = contrast_boost + c;
    }
    /* ---- end of adaptation ---- */

    void *params = dtb__memdup(m->params, m->params_size);
    *_tq_field(m, params, path) = value;
    const gboolean changed = memcmp(params, m->params, m->params_size) != 0;
    // desktop adds the history item in any case
    _tq_commit(m, params);
    g_free(params);
    json_builder_set_member_name(b, "values");
    json_builder_begin_object(b);
    json_builder_set_member_name(b, path);
    if(isfinite(value)) json_builder_add_double_value(b, value);
    else json_builder_add_null_value(b);
    json_builder_end_object(b);
    json_builder_set_member_name(b, "histogram_before");
    json_builder_begin_object(b);
    _hist_json(b, &h);
    json_builder_end_object(b);
    json_builder_set_member_name(b, "switched_on");
    json_builder_add_boolean_value(b, FALSE);
    json_builder_set_member_name(b, "changed");
    json_builder_add_boolean_value(b, changed);
  }
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* 1 = no such action here */
int dtb__module_action_p9c(dt_iop_module_t *m, const char *action, JsonObject *args, char **result)
{
  if(dt_iop_module_is(m, "toneequal") && !strcmp(action, "mask_histogram")) return _act_mask_histogram(m, args, result);
  if(dt_iop_module_is(m, "toneequal") && !strcmp(action, "auto")) return _act_auto(m, args, result);
  return 1;
}
