// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge, brief P6g item 1 (docs/briefs/P6g-p6a-leftovers.md): the
 * "auto" and analyze actions P6a left out, each as the module's own code does
 * it on desktop:
 *
 *   levels         auto                 levels.c dt_iop_levels_autoadjust_callback on the histogram the
 *                                       pipe collects for the module (pixelpipe_hb.c _histogram_collect)
 *   basicadj       auto {area?}         basicadj.c _auto_levels_callback / the region tool, then process()'s
 *                                       _auto_exposure on the module's input (preview pipe)
 *   colorharmonizer analyze             colorharmonizer.c _auto_detect_callback on the hue histogram process()
 *                                       collects (_update_histogram)
 *   colorbalance   pick {which, area, patches?}
 *                                       colorbalance.c color_picker_apply: the seven pickers and the two auto
 *                                       optimizers; the patches desktop keeps in its panel are passed in and
 *                                       returned (the app keeps them)
 *   spektrafilm    pick {which, area}   spektrafilm.c color_picker_apply: the boost or the output scale solved
 *                                       on the film simulation the module built in the pipe (its own d->sim)
 *
 * Code marked "copied verbatim" is the text of the pinned darktable source,
 * unchanged; where a function reads desktop's panel, the copy marked
 * "adapted" says what changed. Engine test C48 (dtb_pickref p6g) runs
 * desktop's own functions, compiled from the source, against these actions.
 */
#include "dtb_internal.h"

#include "common/colorspaces.h"
#include "common/colorspaces_inline_conversions.h"
#include "common/chromatic_adaptation.h"
#include "common/color_harmony.h"
#include "common/color_ryb.h"
#include "common/histogram.h"
#include "common/iop_profile.h"
#include "common/math.h"
#include "common/rgb_norms.h"
#include "common/spektra_sim.h"

#include <float.h>
#include <math.h>
#include <string.h>

static float *_ffield(dt_iop_module_t *m, void *blob, const char *path)
{
  dtb_field_ref_t r;
  if(dtb__field_resolve(m, blob, path, &r) || r.f->header.type != DT_INTROSPECTION_TYPE_FLOAT) return NULL;
  return (float *)r.p;
}

static void _commit(dt_iop_module_t *m, const void *params)
{
  dtb__change_begin(DTB_CHANGE_OTHER, m);
  memcpy(m->params, params, m->params_size);
  dtb__history_add(m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, m);
}

/* desktop switches the module on with its first change (dt_dev_add_history_item(..., TRUE)); the actions that need
 * the module's input in the pipe switch it on first, as rgb levels' "auto" (P6a): one item */
static void _switch_on(dt_iop_module_t *m)
{
  if(m->enabled) return;
  dtb__change_begin(DTB_CHANGE_OTHER, m);
  dtb__history_add(m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, m);
}

static const char *_arg_s(JsonObject *a, const char *k, const char *def)
{
  if(!a || !json_object_has_member(a, k)) return def;
  JsonNode *n = json_object_get_member(a, k);
  return JSON_NODE_HOLDS_VALUE(n) && json_node_get_value_type(n) == G_TYPE_STRING ? json_node_get_string(n) : NULL;
}

static gboolean _has_area(JsonObject *a)
{
  return a && (json_object_has_member(a, "area") || json_object_has_member(a, "point"));
}

static void _values(JsonBuilder *b, dt_iop_module_t *m, const void *params, const char *const *paths, const int n)
{
  json_builder_set_member_name(b, "values");
  json_builder_begin_object(b);
  for(int i = 0; i < n; i++)
  {
    const float *v = _ffield(m, (void *)params, paths[i]);
    json_builder_set_member_name(b, paths[i]);
    if(v && isfinite(*v)) json_builder_add_double_value(b, *v);
    else json_builder_add_null_value(b);
  }
  json_builder_end_object(b);
}

/* ================================================================== */
/* levels (legacy): "auto"                                             */

/* ---- copied verbatim from src/develop/pixelpipe_hb.c ---- */
static void _histogram_collect(dt_dev_pixelpipe_iop_t *piece,
                               const void *pixel,
                               const dt_iop_roi_t *roi,
                               uint32_t **histogram,
                               uint32_t *histogram_max)
{
  dt_dev_histogram_collection_params_t histogram_params = piece->histogram_params;

  dt_histogram_roi_t histogram_roi;

  // if the current module does did not specified its own ROI, use the full ROI
  if(histogram_params.roi == NULL)
  {
    histogram_roi = (dt_histogram_roi_t){
      .width = roi->width,
      .height = roi->height,
      .crop_x = 0,
      .crop_y = 0,
      .crop_right = 0,
      .crop_bottom = 0
    };

    histogram_params.roi = &histogram_roi;
  }

  const dt_iop_colorspace_type_t cst =
    piece->module->input_colorspace(piece->module, piece->pipe, piece);

  dt_histogram_helper(&histogram_params, &piece->histogram_stats, cst,
                      piece->module->histogram_cst,
                      pixel, histogram, histogram_max,
                      piece->module->histogram_middle_grey,
                      dt_ioppr_get_pipe_work_profile_info(piece->pipe));
}
/* ---- copied verbatim from src/iop/levels.c ---- */
static void dt_iop_levels_compute_levels_manual(const uint32_t *histogram, float *levels)
{
  if(!histogram) return;

  // search histogram for min (search from bottom)
  for(int k = 0; k <= 4 * 255; k += 4)
  {
    if(histogram[k] > 1)
    {
      levels[0] = ((float)(k) / (4 * 256));
      break;
    }
  }
  // then for max (search from top)
  for(int k = 4 * 255; k >= 0; k -= 4)
  {
    if(histogram[k] > 1)
    {
      levels[2] = ((float)(k) / (4 * 256));
      break;
    }
  }
  levels[1] = levels[0] / 2 + levels[2] / 2;
}
/* ---- end of copy ---- */

typedef struct _levels_auto_t
{
  float levels[3];
  gboolean done;
  uint32_t pixels, bins;
} _levels_auto_t;

/* the histogram the pipe collects for levels (commit_params: bins_count 256, the module's input colour space, its
 * histogram_cst), then desktop's computation on it */
static void _levels_auto_fn(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in,
                            const dt_iop_roi_t *roi_in, void *user)
{
  _levels_auto_t *a = user;
  uint32_t *histogram = NULL;
  uint32_t histogram_max[4] = { 0 };
  dt_dev_histogram_stats_t saved = piece->histogram_stats;
  _histogram_collect(piece, in, roi_in, &histogram, histogram_max);
  a->pixels = piece->histogram_stats.pixels;
  a->bins = piece->histogram_stats.bins_count;
  piece->histogram_stats = saved;
  // desktop's callback reads self->histogram: 4 x bins_count values (preview pipe, _collect_histogram_on_CPU)
  dt_iop_levels_compute_levels_manual(histogram, a->levels);
  dt_free_align(histogram);
  a->done = TRUE;
}

/* auto: levels.c dt_iop_levels_autoadjust_callback; one history item */
static int _act_levels_auto(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  static const char *const paths[3] = { "levels[0]", "levels[1]", "levels[2]" };
  float *lv = _ffield(m, m->params, paths[0]);
  if(!lv || !_ffield(m, m->params, paths[2])) return dtb__err(DTB_E_ENGINE, "levels has no levels[3] (upstream changed?)");
  dtb_field_ref_t mode;
  if(dtb__field_resolve(m, m->params, "mode", &mode) || *(const int *)mode.p != 0)
    return dtb__err(DTB_E_ARG, "levels' auto is in its manual mode only (desktop shows the button there)");
  _switch_on(m);
  _levels_auto_t st = { { 0 } };
  lv = _ffield(m, m->params, paths[0]);
  memcpy(st.levels, lv, sizeof(st.levels));
  int r = dtb__module_input(m, _levels_auto_fn, &st);
  if(r) return r;
  if(!st.done) return dtb__err(DTB_E_ENGINE, "levels did not run");
  void *params = dtb__memdup(m->params, m->params_size);
  memcpy(_ffield(m, params, paths[0]), st.levels, sizeof(st.levels));
  const gboolean changed = memcmp(params, m->params, m->params_size) != 0;
  // desktop adds the history item in any case
  _commit(m, params);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  _values(b, m, params, paths, 3);
  json_builder_set_member_name(b, "histogram_pixels");
  json_builder_add_int_value(b, st.pixels);
  json_builder_set_member_name(b, "histogram_bins");
  json_builder_add_int_value(b, st.bins);
  json_builder_set_member_name(b, "changed");
  json_builder_add_boolean_value(b, changed);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  g_free(params);
  return DTB_OK;
}

/* ================================================================== */
/* basic adjustments: "auto" and its area tool                         */

/* ---- copied verbatim from src/iop/basicadj.c ---- */
typedef struct dt_iop_basicadj_params_t
{
  float black_point;    /* $MIN: -1.0 $MAX: 1.0 $DEFAULT: 0.0
                           $DESCRIPTION:"black level correction" */
  float exposure;       // $MIN: -18.0 $MAX: 18.0 $DEFAULT: 0.0
  float hlcompr;        /* $MIN: 0 $MAX: 500.0 $DEFAULT: 0.0
                           $DESCRIPTION:"highlight compression" */
  float hlcomprthresh;
  float contrast;       // $MIN: -1.0 $MAX: 5.0 $DEFAULT: 0.0
  dt_iop_rgb_norms_t preserve_colors; /* $DEFAULT: DT_RGB_NORM_LUMINANCE
                                         $DESCRIPTION:"preserve colors" */
  float middle_grey;    // $MIN: 0.05 $MAX: 100 $DEFAULT: 18.42 $DESCRIPTION: "middle gray"
  float brightness;     // $MIN: -4.0 $MAX: 4.0 $DEFAULT: 0.0
  float saturation;     // $MIN: -1.0 $MAX: 1.0 $DEFAULT: 0.0
  float vibrance;       // $MIN: -1.0 $MAX: 1.0 $DEFAULT: 0.0
  float clip;           // $MIN: -1.0 $MAX: 1.0 $DEFAULT: 0.0
} dt_iop_basicadj_params_t;

static inline int64_t doubleToRawLongBits(double d)
{
  union {
    double f;
    int64_t i;
  } tmp;
  tmp.f = d;
  return tmp.i;
}

static inline double longBitsToDouble(int64_t i)
{
  union {
    double f;
    int64_t i;
  } tmp;
  tmp.i = i;
  return tmp.f;
}

static inline int ilogbp1(double d)
{
  const int m = d < 4.9090934652977266E-91;
  d = m ? 2.037035976334486E90 * d : d;
  int q = (doubleToRawLongBits(d) >> 52) & 0x7ff;
  q = m ? q - (300 + 0x03fe) : q - 0x03fe;
  return q;
}

// calculate  x * 2^q
static inline double ldexpk(double x, int32_t q)
{
  int32_t m = q < 0 ? -1 : 0;
  m = (((m + q) >> 9) - m) << 7;
  q = q - (m << 2);
  double u = longBitsToDouble(((int64_t)(m + 0x3ff)) << 52);
  double u2 = u * u;
  u2 = u2 * u2;
  x = x * u2;
  u = longBitsToDouble(((int64_t)(q + 0x3ff)) << 52);
  return x * u;
}

static inline double xlog(double d)
{
  // since this is a local function and we know that xlog will only be
  // called with values 1 <= d <= 65537, there is no need to check for
  // d == INFINITY or d <= 0 and return +/-INFINITY or NAN.

  const int e = ilogbp1(d * 0.7071);
  const double m = ldexpk(d, -e);

  double x = (m - 1) / (m + 1);
  const double x2 = x * x;

  double t = 0.148197055177935105296783;
  t = fma(t, x2, 0.153108178020442575739679);
  t = fma(t, x2, 0.181837339521549679055568);
  t = fma(t, x2, 0.22222194152736701733275);
  t = fma(t, x2, 0.285714288030134544449368);
  t = fma(t, x2, 0.399999999989941956712869);
  t = fma(t, x2, 0.666666666666685503450651);
  t = fma(t, x2, 2);

  x = x * t + 0.693147180559945286226764 * e;
  return x;
}

static inline double gamma2(double x)
{
  const double sRGBGammaCurve = 2.4;
  return (x <= 0.00304) ? (x * 12.92) : (1.055 * exp(log(x) / sRGBGammaCurve) - 0.055);
}

static inline double igamma2(double x)
{
  const double sRGBGammaCurve = 2.4;
  return (x <= 0.03928) ? (x / 12.92) : (exp(log((x + 0.055) / 1.055) * sRGBGammaCurve));
}

static void _get_auto_exp_histogram(const float *const img, const int width, const int height, int *box_area,
                                    uint32_t **_histogram, unsigned int *_hist_size, int *_histcompr)
{
  const int ch = 4;
  const int histcompr = 3;
  const unsigned int hist_size = 65536 >> histcompr;
  uint32_t *histogram = NULL;
  const float mul = hist_size;

  histogram = dt_alloc_align_type(uint32_t, hist_size);
  if(histogram == NULL) goto cleanup;

  memset(histogram, 0, sizeof(uint32_t) * hist_size);

  if(box_area[2] > box_area[0] && box_area[3] > box_area[1])
  {
    for(int y = box_area[1]; y <= box_area[3]; y++)
    {
      const float *const in = img + (size_t)ch * width * y;
      for(int x = box_area[0]; x <= box_area[2]; x++)
      {
        const float *const pixel = in + x * ch;

        for(int c = 0; c < 3; c++)
        {
          if(pixel[c] <= 0.f)
          {
            histogram[0]++;
          }
          else if(pixel[c] >= 1.f)
          {
            histogram[hist_size - 1]++;
          }
          else
          {
            const uint32_t R = (uint32_t)(pixel[c] * mul);
            histogram[R]++;
          }
        }
      }
    }
  }
  else
  {
    for(int i = 0; i < width * height * ch; i += ch)
    {
      const float *const pixel = img + i;

      for(int c = 0; c < 3; c++)
      {
        if(pixel[c] <= 0.f)
        {
          histogram[0]++;
        }
        else if(pixel[c] >= 1.f)
        {
          histogram[hist_size - 1]++;
        }
        else
        {
          const uint32_t R = (uint32_t)(pixel[c] * mul);
          histogram[R]++;
        }
      }
    }
  }

cleanup:
  *_histogram = histogram;
  *_hist_size = hist_size;
  *_histcompr = histcompr;
}

static void _get_sum_and_average(const uint32_t *const histogram, const int hist_size, float *_sum, float *_avg)
{
  float sum = 0.f;
  float avg = 0.f;

  for(int i = 0; i < hist_size; i++)
  {
    float val = histogram[i];
    sum += val;
    avg += i * val;
  }

  avg /= sum;

  *_sum = sum;
  *_avg = avg;
}

static inline float hlcurve(const float level, const float hlcomp, const float hlrange)
{
  if(hlcomp > 0.0f)
  {
    float val = level + (hlrange - 1.f);

    // to avoid division by zero
    if(val == 0.0f)
    {
      val = 0.000001f;
    }

    float Y = val / hlrange;
    Y *= hlcomp;

    // to avoid log(<=0)
    if(Y <= -1.0f)
    {
      Y = -.999999f;
    }

    float R = hlrange / (val * hlcomp);
    return log1pf(Y) * R;
  }
  else
  {
    return 1.f;
  }
}

static void _get_auto_exp(const uint32_t *const histogram, const unsigned int hist_size, const int histcompr,
                          const float defgain, const float clip, const float midgray, float *_expcomp,
                          float *_bright, float *_contr, float *_black, float *_hlcompr, float *_hlcomprthresh)
{
  float expcomp = 0.f;
  float black = 0.f;
  float bright = 0.f;
  float contr = 0.f;
  float hlcompr = 0.f;
  float hlcomprthresh = 0.f;

  float scale = 65536.0f;

  const int imax = 65536 >> histcompr;
  int overex = 0;
  float sum = 0.f, hisum = 0.f, losum = 0.f;
  float ave = 0.f;

  // find average luminance
  _get_sum_and_average(histogram, hist_size, &sum, &ave);

  // find median of luminance
  int median = 0, count = histogram[0];

  while(count < sum / 2)
  {
    median++;
    count += histogram[median];
  }

  if(median == 0 || ave < 1.f) // probably the image is a blackframe
  {
    expcomp = 0.f;
    black = 0.f;
    bright = 0.f;
    contr = 0.f;
    hlcompr = 0.f;
    hlcomprthresh = 0.f;
    goto cleanup;
  }

  // compute std dev on the high and low side of median
  // and octiles of histogram
  float octile[8] = { 0.f, 0.f, 0.f, 0.f, 0.f, 0.f, 0.f, 0.f }, ospread = 0.f;
  count = 0;

  int i = 0;

  for(; i < MIN((int)ave, imax); i++)
  {
    if(count < 8)
    {
      octile[count] += histogram[i];

      if(octile[count] > sum / 8.f || (count == 7 && octile[count] > sum / 16.f))
      {
        octile[count] = xlog(1. + (float)i) / log(2.f);
        count++;
      }
    }

    losum += histogram[i];
  }

  for(; i < imax; i++)
  {
    if(count < 8)
    {
      octile[count] += histogram[i];

      if(octile[count] > sum / 8.f || (count == 7 && octile[count] > sum / 16.f))
      {
        octile[count] = xlog(1.f + (float)i) / log(2.f);
        count++;
      }
    }

    hisum += histogram[i];
  }

  // probably the image is a blackframe
  if(losum == 0.f || hisum == 0.f)
  {
    expcomp = 0.f;
    black = 0.f;
    bright = 0.f;
    contr = 0.f;
    hlcompr = 0.f;
    hlcomprthresh = 0.f;
    goto cleanup;
  }

  // if very overxposed image
  if(octile[6] > log1pf((float)imax) / log2(2.f))  //*** Is this correct?  log2(2) == 1
  {
    octile[6] = 1.5f * octile[5] - 0.5f * octile[4];
    overex = 2;
  }

  // if overexposed
  if(octile[7] > log1pf((float)imax) / log2(2.f))  //*** Is this correct?  log2(2) == 1
  {
    octile[7] = 1.5f * octile[6] - 0.5f * octile[5];
    overex = 1;
  }

  // store values of octile[6] and octile[7] for calculation of exposure compensation
  // if we don't do this and the pixture is underexposed, calculation of exposure compensation assumes
  // that it's overexposed and calculates the wrong direction
  float oct6, oct7;
  oct6 = octile[6];
  oct7 = octile[7];

  for(int ii = 1; ii < 8; ii++)
  {
    if(octile[ii] == 0.0f)
    {
      octile[ii] = octile[ii - 1];
    }
  }

  // compute weighted average separation of octiles
  // for future use in contrast setting
  for(int ii = 1; ii < 6; ii++)
  {
    ospread += (octile[ii + 1] - octile[ii])
               / MAX(0.5f, (ii > 2 ? (octile[ii + 1] - octile[3]) : (octile[3] - octile[ii])));
  }

  ospread /= 5.f;

  // probably the image is a blackframe
  if(ospread <= 0.f)
  {
    expcomp = 0.f;
    black = 0.f;
    bright = 0.f;
    contr = 0.f;
    hlcompr = 0.f;
    hlcomprthresh = 0.f;
    goto cleanup;
  }

  // compute clipping points based on the original histograms (linear, without exp comp.)
  unsigned int clipped = 0;
  int rawmax = (imax)-1;

  while(histogram[rawmax] + clipped <= 0 && rawmax > 1)
  {
    clipped += histogram[rawmax];
    rawmax--;
  }

  // compute clipped white point
  unsigned int clippable = (int)(sum * clip);
  clipped = 0;
  int whiteclip = (imax)-1;

  while(whiteclip > 1 && (histogram[whiteclip] + clipped) <= clippable)
  {
    clipped += histogram[whiteclip];
    whiteclip--;
  }

  // compute clipped black point
  clipped = 0;
  int shc = 0;

  while(shc < whiteclip - 1 && histogram[shc] + clipped <= clippable)
  {
    clipped += histogram[shc];
    shc++;
  }

  // rescale to 65535 max
  rawmax <<= histcompr;
  whiteclip <<= histcompr;
  ave = ave * (1 << histcompr);
  median <<= histcompr;
  shc <<= histcompr;

  // compute exposure compensation as geometric mean of the amount that
  // sets the mean or median at middle gray, and the amount that sets the estimated top
  // of the histogram at or near clipping.
  const float expcomp1 = (logf(midgray * scale / (ave - shc + midgray * shc))) / M_LN2f;
  float expcomp2;

  if(overex == 0) // image is not overexposed
  {
    expcomp2 = 0.5f * ((15.5f - histcompr - (2.f * oct7 - oct6)) + logf(scale / rawmax) / M_LN2f);
  }
  else
  {
    expcomp2 = 0.5f * ((15.5f - histcompr - (2.f * octile[7] - octile[6])) + logf(scale / rawmax) / M_LN2f);
  }

  if(fabsf(expcomp1) - fabsf(expcomp2) > 1.f) // for great expcomp
  {
    expcomp = (expcomp1 * fabsf(expcomp2) + expcomp2 * fabsf(expcomp1)) / (fabsf(expcomp1) + fabsf(expcomp2));
  }
  else
  {
    expcomp = 0.5 * (double)expcomp1 + 0.5 * (double)expcomp2; // for small expcomp
  }

  const float gain = expf(expcomp * M_LN2f);

  const float corr = sqrtf(gain * scale / rawmax);
  black = shc * corr;

  // now tune hlcompr to bring back rawmax to 65535
  hlcomprthresh = 0.f;
  // this is a series approximation of the actual formula for comp,
  // which is a transcendental equation
  const float comp = (gain * ((float)whiteclip) / scale - 1.f) * 2.3f; // 2.3 instead of 2 to increase slightly comp
  hlcompr = (comp / (fmaxf(0.0f, expcomp) + 1.0f));
  hlcompr = fmaxf(0.f, fminf(100.f, hlcompr));

  // now find brightness if gain didn't bring ave to midgray using
  // the envelope of the actual 'control cage' brightness curve for simplicity
  const float midtmp = gain * sqrtf(median * ave) / scale;

  if(midtmp < 0.1f)
  {
    bright = (midgray - midtmp) * 15.0f / (midtmp);
  }
  else
  {
    bright = (midgray - midtmp) * 15.0f / (0.10833 - 0.0833f * midtmp);
  }

  bright = 0.25f * MAX(0.f, bright);

  // compute contrast that spreads the average spacing of octiles
  contr = (midgray * 100.f) * (1.1f - ospread);
  contr = MAX(0.f, MIN(100.f, contr));
  // take gamma into account
  double whiteclipg = gamma2(whiteclip * corr);

  float gavg = 0.f;

  float val = 0.f;
  const float increment = corr * (1 << histcompr);

  for(int ii = 0; ii<65536>> histcompr; ii++)
  {
    // gavg += histogram[ii] * _get_LUTf(gamma2curve, gamma2curve_size, val);
    gavg += histogram[ii] * gamma2(val);
    val += increment;
  }

  gavg /= sum;

  if(black < gavg)
  {
    const int maxwhiteclip = (gavg - black) * 4 / 3
                             + black; // don't let whiteclip be so large that the histogram average goes above 3/4

    if(whiteclipg < maxwhiteclip)
    {
      whiteclipg = maxwhiteclip;
    }
  }

  whiteclipg
      = igamma2(whiteclipg); // need to inverse gamma transform to get correct exposure compensation parameter

  // correction with gamma
  black = (black / whiteclipg);

  expcomp = CLAMP(expcomp, -5.0f, 12.0f);

  bright = MAX(-100.f, MIN(bright, 100.f));

cleanup:
  black /= 100.f;
  bright /= 100.f;
  contr /= 100.f;

  if(dt_isnan(expcomp))
  {
    expcomp = 0.f;
    dt_print(DT_DEBUG_ALWAYS, "[_get_auto_exp] expcomp is NaN!");
  }
  if(dt_isnan(black))
  {
    black = 0.f;
    dt_print(DT_DEBUG_ALWAYS, "[_get_auto_exp] black is NaN!");
  }
  if(dt_isnan(bright))
  {
    bright = 0.f;
    dt_print(DT_DEBUG_ALWAYS, "[_get_auto_exp] bright is NaN!");
  }
  if(dt_isnan(contr))
  {
    contr = 0.f;
    dt_print(DT_DEBUG_ALWAYS, "[_get_auto_exp] contr is NaN!");
  }
  if(dt_isnan(hlcompr))
  {
    hlcompr = 0.f;
    dt_print(DT_DEBUG_ALWAYS, "[_get_auto_exp] hlcompr is NaN!");
  }
  if(dt_isnan(hlcomprthresh))
  {
    hlcomprthresh = 0.f;
    dt_print(DT_DEBUG_ALWAYS, "[_get_auto_exp] hlcomprthresh is NaN!");
  }

  *_expcomp = expcomp;
  *_black = black;
  *_bright = bright;
  *_contr = contr;
  *_hlcompr = hlcompr;
  *_hlcomprthresh = hlcomprthresh;
}

static void _auto_exposure(const float *const img, const int width, const int height, int *box_area,
                           const float clip, const float midgray, float *_expcomp, float *_bright, float *_contr,
                           float *_black, float *_hlcompr, float *_hlcomprthresh)
{
  uint32_t *histogram = NULL;
  unsigned int hist_size = 0;
  int histcompr = 0;

  const float defGain = 0.0f;

  _get_auto_exp_histogram(img, width, height, box_area, &histogram, &hist_size, &histcompr);
  _get_auto_exp(histogram, hist_size, histcompr, defGain, clip, midgray, _expcomp, _bright, _contr, _black,
                _hlcompr, _hlcomprthresh);

  if(histogram) dt_free_align(histogram);
}
/* ---- end of copy ---- */

/* basicadj.c _get_selected_area, adapted: desktop's g->box_cood passed in (as rgb levels', p6a_actions.c) */
static void _basicadj_selected_area(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *box_in,
                                    const dt_iop_roi_t *const roi_in, int *box_out)
{
  box_out[0] = box_out[1] = box_out[2] = box_out[3] = 0;
  const int width = roi_in->width;
  const int height = roi_in->height;
  dt_boundingbox_t box_cood = { box_in[0], box_in[1], box_in[2], box_in[3] };
  box_cood[0] *= piece->pipe->iwidth;
  box_cood[1] *= piece->pipe->iheight;
  box_cood[2] *= piece->pipe->iwidth;
  box_cood[3] *= piece->pipe->iheight;
  dt_dev_distort_transform_plus(self->dev, piece->pipe, self->iop_order, DT_DEV_TRANSFORM_DIR_BACK_INCL, box_cood, 2);
  box_cood[0] *= roi_in->scale;
  box_cood[1] *= roi_in->scale;
  box_cood[2] *= roi_in->scale;
  box_cood[3] *= roi_in->scale;
  box_cood[0] -= roi_in->x;
  box_cood[1] -= roi_in->y;
  box_cood[2] -= roi_in->x;
  box_cood[3] -= roi_in->y;
  int box[4];
  box[0] = fminf(box_cood[0], box_cood[2]);
  box[1] = fminf(box_cood[1], box_cood[3]);
  box[2] = fmaxf(box_cood[0], box_cood[2]);
  box[3] = fmaxf(box_cood[1], box_cood[3]);
  if(!(box[0] >= width || box[1] >= height || box[2] < 0 || box[3] < 0))
  {
    for(int k = 0; k < 4; k += 2) box[k] = MIN(width - 1, MAX(0, box[k]));
    for(int k = 1; k < 4; k += 2) box[k] = MIN(height - 1, MAX(0, box[k]));
    if(!(box[2] - box[0] < 1 || box[3] - box[1] < 1))
    {
      box_out[0] = box[0];
      box_out[1] = box[1];
      box_out[2] = box[2];
      box_out[3] = box[3];
    }
  }
}

typedef struct _basicadj_auto_t
{
  dt_iop_basicadj_params_t params;  // desktop's g->params
  float box_cood[4];                // desktop's g->box_cood: 0 = the whole picture
  gboolean done;
} _basicadj_auto_t;

/* process(): "process auto levels" (the CPU path; process_cl copies its input to the host and does the same) */
static void _basicadj_auto_fn(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *ivoid,
                              const dt_iop_roi_t *roi_in, void *user)
{
  _basicadj_auto_t *a = user;
  int box[4] = { 0 };
  _basicadj_selected_area(self, piece, a->box_cood, roi_in, box);
  _auto_exposure((const float *const)ivoid, roi_in->width, roi_in->height, box, a->params.clip,
                 a->params.middle_grey / 100.f, &a->params.exposure, &a->params.brightness, &a->params.contrast,
                 &a->params.black_point, &a->params.hlcompr, &a->params.hlcomprthresh);
  a->done = TRUE;
}

/* auto {area?}: "auto" (the whole picture) or the area tool's region; desktop switches the module on first (its own
 * history item), then _develop_ui_pipe_finished_callback writes g->params: one item */
static int _act_basicadj_auto(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  if(m->params_size != sizeof(dt_iop_basicadj_params_t))
    return dtb__err(DTB_E_ENGINE, "basicadj's parameters are %d bytes, the copy's %d (upstream changed?)", m->params_size,
                    (int)sizeof(dt_iop_basicadj_params_t));
  _basicadj_auto_t st = { 0 };
  if(_has_area(a))
  {
    float area[4];
    const int r = dtb__read_area(a, area);
    if(r) return r;
    dtb__area_to_input(area, st.box_cood);
  }
  _switch_on(m);
  memcpy(&st.params, m->params, sizeof(st.params));
  int r = dtb__module_input(m, _basicadj_auto_fn, &st);
  if(r) return r;
  if(!st.done) return dtb__err(DTB_E_ENGINE, "basicadj did not run");
  const gboolean changed = memcmp(&st.params, m->params, sizeof(st.params)) != 0;
  _commit(m, &st.params);
  static const char *const paths[6] = { "exposure", "brightness", "contrast", "black_point", "hlcompr", "hlcomprthresh" };
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  _values(b, m, &st.params, paths, 6);
  json_builder_set_member_name(b, "changed");
  json_builder_add_boolean_value(b, changed);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* ================================================================== */
/* color harmonizer: "analyze"                                         */

/* ---- copied verbatim from src/iop/colorharmonizer.c ---- */
#define COLORHARMONIZER_HUE_BINS 360
#define COLORHARMONIZER_MAX_NODES 4
#define COLORHARMONIZER_RYB_INVERSE_STEPS 720

static float s_ucs_to_ryb_lut[COLORHARMONIZER_RYB_INVERSE_STEPS];
static float s_ryb_to_ucs_lut[COLORHARMONIZER_RYB_INVERSE_STEPS];

typedef enum dt_iop_colorharmonizer_rule_t
{
  DT_COLORHARMONIZER_MONOCHROMATIC = 0,           // $DESCRIPTION: "monochromatic"
  DT_COLORHARMONIZER_ANALOGOUS = 1,               // $DESCRIPTION: "analogous"
  DT_COLORHARMONIZER_ANALOGOUS_COMPLEMENTARY = 2, // $DESCRIPTION: "analogous complementary"
  DT_COLORHARMONIZER_COMPLEMENTARY = 3,           // $DESCRIPTION: "complementary"
  DT_COLORHARMONIZER_SPLIT_COMPLEMENTARY = 4,     // $DESCRIPTION: "split complementary"
  DT_COLORHARMONIZER_DYAD = 5,                    // $DESCRIPTION: "dyad"
  DT_COLORHARMONIZER_TRIAD = 6,                   // $DESCRIPTION: "triad"
  DT_COLORHARMONIZER_TETRAD = 7,                  // $DESCRIPTION: "tetrad"
  DT_COLORHARMONIZER_SQUARE = 8,                  // $DESCRIPTION: "square"
  DT_COLORHARMONIZER_CUSTOM = 9                   // $DESCRIPTION: "custom"
} dt_iop_colorharmonizer_rule_t;

static inline float wrap_hue(float h)
{
  h = fmodf(h, 1.0f);
  if(h < 0.0f) h += 1.0f;
  return h;
}

static inline float _hue_lerp(float a, float b, const float t)
{
  if(b - a >  0.5f) b -= 1.0f;
  else if(a - b >  0.5f) a -= 1.0f;
  float r = a + t * (b - a);
  if(r < 0.0f) r += 1.0f;
  return r;
}

static inline float _ucs_to_ryb_fast(const float ucs)
{
  const float pos  = ucs * COLORHARMONIZER_RYB_INVERSE_STEPS;
  const int   i0   = (int)pos % COLORHARMONIZER_RYB_INVERSE_STEPS;
  const int   i1   = (i0 + 1) % COLORHARMONIZER_RYB_INVERSE_STEPS;
  return _hue_lerp(s_ucs_to_ryb_lut[i0], s_ucs_to_ryb_lut[i1], pos - (int)pos);
}

static inline float _ryb_to_ucs_fast(const float ryb)
{
  const float pos  = ryb * COLORHARMONIZER_RYB_INVERSE_STEPS;
  const int   i0   = (int)pos % COLORHARMONIZER_RYB_INVERSE_STEPS;
  const int   i1   = (i0 + 1) % COLORHARMONIZER_RYB_INVERSE_STEPS;
  return _hue_lerp(s_ryb_to_ucs_lut[i0], s_ryb_to_ucs_lut[i1], pos - (int)pos);
}

static float _find_max_chroma(const float hue)
{
  const float L_white = Y_to_dt_UCS_L_star(1.0f);
  const float H = hue * DT_2PI_F - M_PI_F;  // [0,1) → [-π, π]
  const float J = 0.65f;                         // ≈ Y=0.29, mid-brightness

  float C_lo = 0.f, C_hi = 2.f;
  for(int iter = 0; iter < 16; iter++)
  {
    const float C_mid = (C_lo + C_hi) * 0.5f;
    dt_aligned_pixel_t JCH = { J, C_mid, H, 0.f };
    dt_aligned_pixel_t sRGB;
    dt_UCS_JCH_to_sRGB(JCH, L_white, sRGB);
    if(sRGB[0] >= 0.f && sRGB[1] >= 0.f && sRGB[2] >= 0.f
       && sRGB[0] <= 1.f && sRGB[1] <= 1.f && sRGB[2] <= 1.f)
      C_lo = C_mid;
    else
      C_hi = C_mid;
  }
  return C_lo;
}

static void _hue_to_srgb(const float hue,
                         float *r,
                         float *g,
                         float *b)
{
  const float L_white = Y_to_dt_UCS_L_star(1.0f);
  const float H = hue * DT_2PI_F - M_PI_F;
  const float J = 0.65f;

  dt_aligned_pixel_t JCH = { J, _find_max_chroma(hue) * 0.85f, H, 0.f };
  dt_aligned_pixel_t sRGB;
  dt_UCS_JCH_to_sRGB(JCH, L_white, sRGB);
  *r = CLAMP(sRGB[0], 0.f, 1.f);
  *g = CLAMP(sRGB[1], 0.f, 1.f);
  *b = CLAMP(sRGB[2], 0.f, 1.f);
}

static float _ucs_hue_to_ryb_hue(const float ucs_hue)
{
  float r, g, b;
  _hue_to_srgb(ucs_hue, &r, &g, &b);
  const dt_aligned_pixel_t srgb = { r, g, b, 0.f };
  dt_aligned_pixel_t lrgb;
  dt_sRGB_to_linear_sRGB(srgb, lrgb);
  dt_aligned_pixel_t HCV;
  dt_RGB_2_HCV(lrgb, HCV);
  return dt_rgb_hue_to_ryb_hue(HCV[0]);
}

static void _build_hue_luts(void)
{
  for(int i = 0; i < COLORHARMONIZER_RYB_INVERSE_STEPS; i++)
    s_ucs_to_ryb_lut[i] = _ucs_hue_to_ryb_hue(i / (float)COLORHARMONIZER_RYB_INVERSE_STEPS);

  for(int j = 0; j < COLORHARMONIZER_RYB_INVERSE_STEPS; j++)
  {
    const float target = j / (float)COLORHARMONIZER_RYB_INVERSE_STEPS;
    float best_dist = 1.0f, best_ucs = 0.0f;
    for(int i = 0; i < COLORHARMONIZER_RYB_INVERSE_STEPS; i++)
    {
      float d = fabsf(s_ucs_to_ryb_lut[i] - target);
      if(d > 0.5f) d = 1.0f - d;
      if(d < best_dist) { best_dist = d; best_ucs = i / (float)COLORHARMONIZER_RYB_INVERSE_STEPS; }
    }
    s_ryb_to_ucs_lut[j] = best_ucs;
  }
}

static inline void get_harmony_nodes(const dt_iop_colorharmonizer_rule_t rule,
                                     const float anchor_hue,
                                     const float *custom_hue, const int custom_n,
                                     float *nodes, int *num_nodes)
{
  if(rule == DT_COLORHARMONIZER_CUSTOM)
  {
    const int n = CLAMP(custom_n, 1, COLORHARMONIZER_MAX_NODES);
    for(int i = 0; i < n; i++)
      nodes[i] = custom_hue ? custom_hue[i] : 0.0f;
    *num_nodes = n;
    return;
  }

  // Convert the UCS anchor hue to an integer RYB rotation (degrees) and look up
  // the vectorscope geometry table to obtain absolute RYB node positions.
  const int rotation = (int)roundf(_ucs_to_ryb_fast(anchor_hue) * 360.0f) % 360;
  float node_angles[COLORHARMONIZER_MAX_NODES];
  dt_color_harmony_get_sector_angles((dt_color_harmony_type_t)(rule + 1), rotation,
                                     node_angles, num_nodes);
  // Convert each RYB node back to UCS for use in the processing pipeline.
  for(int i = 0; i < *num_nodes; i++)
    nodes[i] = _ryb_to_ucs_fast(node_angles[i]);
}

static float _score_harmony(const float *histo,
                            const int num_bins,
                            const dt_iop_colorharmonizer_rule_t rule,
                            const float anchor_hue)
{
  float nodes[COLORHARMONIZER_MAX_NODES];
  int num_nodes = 1;
  get_harmony_nodes(rule, anchor_hue, NULL, COLORHARMONIZER_MAX_NODES, nodes, &num_nodes);

  if(num_nodes <= 0) return 0.0f;
  const float sigma = 0.5f / (float)num_nodes;
  const float inv_2sigma2 = 1.0f / (2.0f * sigma * sigma);

  float total   = 0.0f;
  float covered = 0.0f;

  for(int b = 0; b < num_bins; b++)
  {
    if(histo[b] <= 0.0f) continue;
    const float h = (b + 0.5f) / (float)num_bins;

    float max_w = 0.0f;
    for(int i = 0; i < num_nodes; i++)
    {
      float d = fabsf(h - nodes[i]);
      if(d > 0.5f) d = 1.0f - d;
      const float w = expf(-d * d * inv_2sigma2);
      if(w > max_w) max_w = w;
    }

    covered += histo[b] * max_w;
    total   += histo[b];
  }

  return (total > 1e-6f) ? (covered / total) : 0.0f;
}

static void _auto_detect_harmony(const float *histo,
                                 const int num_bins,
                                 dt_iop_colorharmonizer_rule_t *best_rule,
                                 float *best_anchor)
{
  // Smooth the histogram with three passes of a circular box filter to
  // suppress noise from individual pixels before scoring.
  float smooth[COLORHARMONIZER_HUE_BINS];
  memcpy(smooth, histo, num_bins * sizeof(float));
  for(int pass = 0; pass < 3; pass++)
  {
    float tmp[COLORHARMONIZER_HUE_BINS];
    for(int b = 0; b < num_bins; b++)
    {
      const int prev = (b - 1 + num_bins) % num_bins;
      const int next = (b + 1) % num_bins;
      tmp[b] = (smooth[prev] + smooth[b] + smooth[next]) * DT_ONE_THIRD;
    }
    memcpy(smooth, tmp, num_bins * sizeof(float));
  }

  float best_score = -1.0f;
  *best_rule   = DT_COLORHARMONIZER_COMPLEMENTARY;
  *best_anchor = 0.0f;

  // Only test predefined (non-custom) rules
  const int num_rules = DT_COLORHARMONIZER_SQUARE + 1;
  const int num_steps = 360; // 1° resolution — 9 × 360 = 3240 combinations, still fast

  for(int r = 0; r < num_rules; r++)
  {
    for(int a = 0; a < num_steps; a++)
    {
      const float anchor = (float)a / (float)num_steps;
      const float score  = _score_harmony(smooth, num_bins,
                                          (dt_iop_colorharmonizer_rule_t)r, anchor);
      if(score > best_score)
      {
        best_score   = score;
        *best_rule   = (dt_iop_colorharmonizer_rule_t)r;
        *best_anchor = anchor;
      }
    }
  }
}
/* ---- end of copy ---- */

typedef struct _harmonizer_t
{
  float histo[COLORHARMONIZER_HUE_BINS];
  gboolean done;
} _harmonizer_t;

/* colorharmonizer.c _update_histogram, adapted: the histogram goes to the caller instead of desktop's panel
 * (g->hue_histogram), and the preview-pipe and panel tests are left out (the bridge's pipe is the one it renders) */
static void _harmonizer_histogram_fn(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *ivoid,
                                     const dt_iop_roi_t *roi_in, void *user)
{
  _harmonizer_t *h = user;
  const dt_iop_order_iccprofile_info_t *const work_profile = dt_ioppr_get_pipe_work_profile_info(piece->pipe);
  if(!work_profile) return;

  const int ch = piece->colors;
  const float L_white = Y_to_dt_UCS_L_star(1.0f);
  float local_histo[COLORHARMONIZER_HUE_BINS] = { 0.0f };

  for(int j = 0; j < roi_in->height; j++)
  {
    const float *src = ((const float *)ivoid) + (size_t)ch * roi_in->width * j;
    for(int i = 0; i < roi_in->width; i++, src += ch)
    {
      dt_aligned_pixel_t px_rgb = { fmaxf(src[0], 0.0f), fmaxf(src[1], 0.0f),
                                    fmaxf(src[2], 0.0f), 0.0f };
      dt_aligned_pixel_t px_JCH;
      dt_ioppr_rgb_matrix_to_dt_UCS_JCH(px_rgb, px_JCH, work_profile->matrix_in_transposed, L_white);

      const float chroma = px_JCH[1];
      if(chroma > 0.01f)
      {
        const float hue = (px_JCH[2] + M_PI_F) / DT_2PI_F;
        const int bin = (int)(hue * COLORHARMONIZER_HUE_BINS) % COLORHARMONIZER_HUE_BINS;
        local_histo[bin] += chroma;
      }
    }
  }
  memcpy(h->histo, local_histo, sizeof(local_histo));
  h->done = TRUE;
}

/* analyze: _auto_detect_callback, _apply_auto_detect_harmony: the rule and the anchor hue that cover the most
 * chromatic energy of the module's input; one history item */
static int _act_colorharmonizer_analyze(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  static gsize luts = 0;
  // init_global: _build_hue_luts once
  if(g_once_init_enter(&luts))
  {
    _build_hue_luts();
    g_once_init_leave(&luts, 1);
  }
  dtb_field_ref_t rule;
  float *anchor = _ffield(m, m->params, "anchor_hue");
  if(!anchor || dtb__field_resolve(m, m->params, "rule", &rule) || rule.f->header.size != sizeof(int))
    return dtb__err(DTB_E_ENGINE, "colorharmonizer has no rule or anchor_hue (upstream changed?)");
  _switch_on(m);
  _harmonizer_t h = { { 0 } };
  int r = dtb__module_input(m, _harmonizer_histogram_fn, &h);
  if(r) return r;
  if(!h.done) return dtb__err(DTB_E_ENGINE, "colorharmonizer did not run (or no working profile)");
  dt_iop_colorharmonizer_rule_t best_rule;
  float best_anchor;
  _auto_detect_harmony(h.histo, COLORHARMONIZER_HUE_BINS, &best_rule, &best_anchor);
  void *params = dtb__memdup(m->params, m->params_size);
  dtb__field_resolve(m, params, "rule", &rule);
  *(int *)rule.p = (int)best_rule;
  *_ffield(m, params, "anchor_hue") = best_anchor;
  const gboolean changed = memcmp(params, m->params, m->params_size) != 0;
  _commit(m, params);
  double total = 0.0;
  for(int k = 0; k < COLORHARMONIZER_HUE_BINS; k++) total += h.histo[k];
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  static const char *const paths[1] = { "anchor_hue" };
  _values(b, m, params, paths, 1);
  json_builder_set_member_name(b, "rule");
  json_builder_add_int_value(b, (int)best_rule);
  json_builder_set_member_name(b, "anchor_hue");
  json_builder_add_double_value(b, best_anchor);
  json_builder_set_member_name(b, "histogram_total");
  json_builder_add_double_value(b, total);
  json_builder_set_member_name(b, "changed");
  json_builder_add_boolean_value(b, changed);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  g_free(params);
  return DTB_OK;
}

/* 5.8 parity: the vectorscope link (_push_to_vectorscope, _apply_harmony_guide). The phone's vectorscope keeps its
 * harmony guide in the app; these two actions convert between it (dt_color_harmony_type_t = rule + 1, rotation in
 * whole RYB degrees) and the module's rule and anchor hue (darktable UCS), with the module's own tables.
 * to_vectorscope: the guide the module shows (custom: type 0 and the nodes' RYB angles, as desktop); writes nothing.
 * from_vectorscope {"harmony": 1..9, "rotation": 0..359}: rule and anchor hue from the guide; one history item. */
static void _harmonizer_luts(void)
{
  static gsize luts = 0;
  if(g_once_init_enter(&luts))
  {
    _build_hue_luts();
    g_once_init_leave(&luts, 1);
  }
}

static int _act_colorharmonizer_to_vectorscope(dt_iop_module_t *m, char **res)
{
  _harmonizer_luts();
  dtb_field_ref_t rule, ncustom;
  float *anchor = _ffield(m, m->params, "anchor_hue");
  if(!anchor || dtb__field_resolve(m, m->params, "rule", &rule) || rule.f->header.size != sizeof(int)
     || dtb__field_resolve(m, m->params, "num_custom_nodes", &ncustom) || ncustom.f->header.size != sizeof(int))
    return dtb__err(DTB_E_ENGINE, "colorharmonizer has no rule, anchor_hue or num_custom_nodes (upstream changed?)");
  const int r = *(int *)rule.p;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "harmony");
  json_builder_add_int_value(b, r == DT_COLORHARMONIZER_CUSTOM ? 0 : r + 1);
  json_builder_set_member_name(b, "rotation");
  json_builder_add_int_value(b, r == DT_COLORHARMONIZER_CUSTOM ? 0 : (int)roundf(_ucs_to_ryb_fast(*anchor) * 360.f) % 360);
  json_builder_set_member_name(b, "custom_angles");
  json_builder_begin_array(b);
  if(r == DT_COLORHARMONIZER_CUSTOM)
  {
    const int n = CLAMP(*(int *)ncustom.p, 0, COLORHARMONIZER_MAX_NODES);
    for(int i = 0; i < n; i++)
    {
      gchar *path = g_strdup_printf("custom_hue[%d]", i);
      float *h = _ffield(m, m->params, path);
      g_free(path);
      json_builder_add_double_value(b, h ? _ucs_to_ryb_fast(*h) : 0.0);
    }
  }
  json_builder_end_array(b);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

static int _act_colorharmonizer_from_vectorscope(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  _harmonizer_luts();
  if(!a || !json_object_has_member(a, "harmony") || !json_object_has_member(a, "rotation"))
    return dtb__err(DTB_E_ARG, "from_vectorscope needs harmony and rotation");
  const gint64 type = json_object_get_int_member(a, "harmony");
  const gint64 rot = json_object_get_int_member(a, "rotation");
  // _apply_harmony_guide's precondition: a standard rule (DT_COLOR_HARMONY_NONE has nothing to import)
  if(type < 1 || type > DT_COLORHARMONIZER_SQUARE + 1)
    return dtb__err(DTB_E_RANGE, "harmony %d: the vectorscope shows no harmony rule (1..%d)", (int)type, DT_COLORHARMONIZER_SQUARE + 1);
  if(rot < 0 || rot > 359) return dtb__err(DTB_E_RANGE, "rotation %d outside 0..359", (int)rot);
  dtb_field_ref_t rule;
  if(!_ffield(m, m->params, "anchor_hue") || dtb__field_resolve(m, m->params, "rule", &rule) || rule.f->header.size != sizeof(int))
    return dtb__err(DTB_E_ENGINE, "colorharmonizer has no rule or anchor_hue (upstream changed?)");
  void *params = dtb__memdup(m->params, m->params_size);
  dtb__field_resolve(m, params, "rule", &rule);
  *(int *)rule.p = (int)type - 1;
  *_ffield(m, params, "anchor_hue") = _ryb_to_ucs_fast(rot / 360.0f);
  const gboolean changed = memcmp(params, m->params, m->params_size) != 0;
  _commit(m, params);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  static const char *const paths[1] = { "anchor_hue" };
  _values(b, m, params, paths, 1);
  json_builder_set_member_name(b, "rule");
  json_builder_add_int_value(b, (int)type - 1);
  json_builder_set_member_name(b, "changed");
  json_builder_add_boolean_value(b, changed);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  g_free(params);
  return DTB_OK;
}

/* ================================================================== */
/* color balance: the seven pickers, "optimize luma", "neutralize      */
/* colors"                                                             */

/* ---- copied verbatim from src/iop/colorbalance.c ---- */
typedef enum dt_iop_colorbalance_mode_t
{
  LIFT_GAMMA_GAIN = 0,    // $DESCRIPTION: "lift, gamma, gain (ProPhoto RGB)"
  SLOPE_OFFSET_POWER = 1, // $DESCRIPTION: "slope, offset, power (ProPhoto RGB)"
  LEGACY = 2              // $DESCRIPTION: "lift, gamma, gain (sRGB)"
} dt_iop_colorbalance_mode_t;

typedef enum _colorbalance_channel_t
{
  CHANNEL_FACTOR = 0,
  CHANNEL_RED,
  CHANNEL_GREEN,
  CHANNEL_BLUE,
  CHANNEL_SIZE
} _colorbalance_channel_t;

typedef enum _colorbalance_levels_t
{
  LIFT = 0,
  GAMMA,
  GAIN,
  LEVELS
} _colorbalance_levels_t;

typedef enum _colorbalance_patch_t
{
  INVALID,
  USER_SELECTED,
  AUTO_SELECTED
} _colorbalance_patch_t;

typedef struct dt_iop_colorbalance_params_t
{
  dt_iop_colorbalance_mode_t mode; // $DEFAULT: SLOPE_OFFSET_POWER
  float lift[CHANNEL_SIZE], gamma[CHANNEL_SIZE], gain[CHANNEL_SIZE]; // $MIN: 0.0 $MAX: 2.0 $DEFAULT: 1.0
  float saturation;     // $MIN: 0.0 $MAX: 2.0 $DEFAULT: 1.0 $DESCRIPTION: "input saturation"
  float contrast;       // $MIN: 0.01 $MAX: 1.99 $DEFAULT: 1.0
  float grey;           // $MIN: 0.1 $MAX: 100.0 $DEFAULT: 18.0 $DESCRIPTION: "contrast fulcrum"
  float saturation_out; // $MIN: 0.0 $MAX: 2.0 $DEFAULT: 1.0 $DESCRIPTION: "output saturation"
} dt_iop_colorbalance_params_t;

typedef struct dt_iop_colorbalance_gui_data_t
{
  GtkWidget *master_box;
  GtkWidget *main_label;
  GtkWidget *main_box;
  GtkWidget *blocks[3];
  GtkWidget *optimizer_box;
  GtkWidget *mode;
  GtkWidget *controls;
  GtkWidget *hue_lift, *hue_gamma, *hue_gain;
  GtkWidget *sat_lift, *sat_gamma, *sat_gain;
  GtkWidget *lift_r, *lift_g, *lift_b, *lift_factor;
  GtkWidget *gamma_r, *gamma_g, *gamma_b, *gamma_factor;
  GtkWidget *gain_r, *gain_g, *gain_b, *gain_factor;
  GtkWidget *saturation, *contrast, *grey, *saturation_out;
  GtkWidget *auto_luma;
  GtkWidget *auto_color;
  float color_patches_lift[3];
  float color_patches_gamma[3];
  float color_patches_gain[3];
  _colorbalance_patch_t color_patches_flags[LEVELS];
  float luma_patches[LEVELS];
  _colorbalance_patch_t luma_patches_flags[LEVELS];
} dt_iop_colorbalance_gui_data_t;

static const dt_aligned_pixel_t zero = { 0.0f, 0.0f, 0.0f, 0.0f };
static const dt_aligned_pixel_t one = { 1.0f, 1.0f, 1.0f, 1.0f };

DT_OMP_DECLARE_SIMD(simdlen(4))
static inline float CDL(float x, float slope, float offset, float power)
{
  float out;
  out = slope * x + offset;
//  out = (out <= 0.0f) ? 0.0f : powf(out, power);
  out = powf(MAX(out, 0.0f), power);
  return out;
}

static inline void _apply_CDL(dt_aligned_pixel_t x,
                              const dt_aligned_pixel_t slope,
                              const dt_aligned_pixel_t offset,
                              const dt_aligned_pixel_t power)
{
  dt_aligned_pixel_t res;
  for_each_channel(c)
    res[c] = slope[c] * x[c] + offset[c];
  dt_vector_max(res, res, zero);	// clip away negatives
  dt_vector_powf(res, power, x);
}
/* ---- end of copy ---- */

/* "one" is used by colorbalance.c's process(), not by the callbacks copied here */
static inline const float *_cb_one(void) { return one; }

/* the callbacks below are copied verbatim; what they do to desktop's widgets is left out here (the app shows the
 * parameters), and the bridge adds the history item itself */
#pragma push_macro("DT_GUARD_GUI_UPDATE")
#pragma push_macro("DT_ENTER_GUI_UPDATE")
#pragma push_macro("DT_LEAVE_GUI_UPDATE")
#undef DT_GUARD_GUI_UPDATE
#undef DT_ENTER_GUI_UPDATE
#undef DT_LEAVE_GUI_UPDATE
#define DT_GUARD_GUI_UPDATE() do {} while(0)
#define DT_ENTER_GUI_UPDATE() do {} while(0)
#define DT_LEAVE_GUI_UPDATE() do {} while(0)
#define dt_bauhaus_slider_set(w, v) ((void)(w), (void)(v))
#define set_HSL_sliders(h, s, p) ((void)(h), (void)(s), (void)(p))
#define dt_dev_add_history_item(dev, self, enable) ((void)(dev), (void)(self))
#define dt_iop_color_picker_reset(self, keep) ((void)(self))

/* ---- copied verbatim from src/iop/colorbalance.c ---- */
static void apply_autogrey(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_colorbalance_params_t *p = self->params;
  dt_iop_colorbalance_gui_data_t *g = self->gui_data;

  dt_aligned_pixel_t XYZ = { 0.0f };
  dt_aligned_pixel_t rgb = { 0.0f };
  dt_Lab_to_XYZ((const float *)self->picked_color, XYZ);
  dt_XYZ_to_prophotorgb((const float *)XYZ, rgb);

  const dt_aligned_pixel_t lift
      = { (p->lift[CHANNEL_RED] + p->lift[CHANNEL_FACTOR] - 2.0f),
          (p->lift[CHANNEL_GREEN] + p->lift[CHANNEL_FACTOR] - 2.0f),
          (p->lift[CHANNEL_BLUE] + p->lift[CHANNEL_FACTOR] - 2.0f) },
      gamma
      = { 2.0f - p->gamma[CHANNEL_RED] * p->gamma[CHANNEL_FACTOR],
          2.0f - p->gamma[CHANNEL_GREEN] * p->gamma[CHANNEL_FACTOR],
          2.0f - p->gamma[CHANNEL_BLUE] * p->gamma[CHANNEL_FACTOR] },
      gain = { p->gain[CHANNEL_RED] * p->gain[CHANNEL_FACTOR], p->gain[CHANNEL_GREEN] * p->gain[CHANNEL_FACTOR],
               p->gain[CHANNEL_BLUE] * p->gain[CHANNEL_FACTOR] };

  _apply_CDL(rgb, gain, lift, gamma);
  for_each_channel(c)
  {
    rgb[c] = CLAMP(rgb[c], 0.0f, 1.0f);
  }

  dt_prophotorgb_to_XYZ((const float *)rgb, XYZ);

  p->grey = XYZ[1] * 100.0f;

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->grey, p->grey);
  DT_LEAVE_GUI_UPDATE();

  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_lift_neutralize(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_colorbalance_params_t *p = self->params;
  dt_iop_colorbalance_gui_data_t *g = self->gui_data;

  dt_aligned_pixel_t XYZ = { 0.0f };
  dt_Lab_to_XYZ((const float *)self->picked_color, XYZ);
  dt_aligned_pixel_t RGB = { 0.0f };
  dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

// Save the patch color for the optimization
  for(int c = 0; c < 3; ++c) g->color_patches_lift[c] = RGB[c];
  g->color_patches_flags[LIFT] = USER_SELECTED;

  // Compute the RGB values after the CDL factors
  for(int c = 0; c < 3; ++c)
    RGB[c] = CDL(RGB[c], p->gain[CHANNEL_FACTOR], p->lift[CHANNEL_FACTOR] - 1.0f, 2.0f - p->gamma[CHANNEL_FACTOR]);

  // Compute the luminance of the average grey
  dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

  // Get the parameter
  for(int c = 0; c < 3; ++c)
    RGB[c] = powf(XYZ[1], 1.0f/(2.0f - p->gamma[c+1])) - RGB[c] * p->gain[c+1];

  p->lift[CHANNEL_RED] = RGB[0] + 1.0f;
  p->lift[CHANNEL_GREEN] = RGB[1] + 1.0f;
  p->lift[CHANNEL_BLUE] = RGB[2] + 1.0f;

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->lift_r, p->lift[CHANNEL_RED]);
  dt_bauhaus_slider_set(g->lift_g, p->lift[CHANNEL_GREEN]);
  dt_bauhaus_slider_set(g->lift_b, p->lift[CHANNEL_BLUE]);
  set_HSL_sliders(g->hue_lift, g->sat_lift, p->lift);
  DT_LEAVE_GUI_UPDATE();

  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_gamma_neutralize(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_colorbalance_params_t *p = self->params;
  dt_iop_colorbalance_gui_data_t *g = self->gui_data;

  dt_aligned_pixel_t XYZ = { 0.0f };
  dt_Lab_to_XYZ((const float *)self->picked_color, XYZ);
  dt_aligned_pixel_t RGB = { 0.0f };
  dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

// Save the patch color for the optimization
  for(int c = 0; c < 3; ++c) g->color_patches_gamma[c] = RGB[c];
  g->color_patches_flags[GAMMA] = USER_SELECTED;

  // Compute the RGB values after the CDL factors
  for(int c = 0; c < 3; ++c)
    RGB[c] = CDL(RGB[c], p->gain[CHANNEL_FACTOR], p->lift[CHANNEL_FACTOR] - 1.0f, 2.0f - p->gamma[CHANNEL_FACTOR]);

  // Compute the luminance of the average grey
  dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

  // Get the parameter
  for(int c = 0; c < 3; ++c) RGB[c] = logf(XYZ[1])/ logf(RGB[c] * p->gain[c + 1] + p->lift[c + 1] - 1.0f);

  p->gamma[CHANNEL_RED] = CLAMP(2.0 - RGB[0], 0.0001f, 2.0f);
  p->gamma[CHANNEL_GREEN] = CLAMP(2.0 - RGB[1], 0.0001f, 2.0f);
  p->gamma[CHANNEL_BLUE] = CLAMP(2.0 - RGB[2], 0.0001f, 2.0f);

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->gamma_r, p->gamma[CHANNEL_RED]);
  dt_bauhaus_slider_set(g->gamma_g, p->gamma[CHANNEL_GREEN]);
  dt_bauhaus_slider_set(g->gamma_b, p->gamma[CHANNEL_BLUE]);
  set_HSL_sliders(g->hue_gamma, g->sat_gamma, p->gamma);
  DT_LEAVE_GUI_UPDATE();

  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_gain_neutralize(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_colorbalance_params_t *p = self->params;
  dt_iop_colorbalance_gui_data_t *g = self->gui_data;

  dt_aligned_pixel_t XYZ = { 0.0f };
  dt_Lab_to_XYZ((const float *)self->picked_color, XYZ);
  dt_aligned_pixel_t RGB = { 0.0f };
  dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

// Save the patch color for the optimization
  for(int c = 0; c < 3; c++) g->color_patches_gain[c] = RGB[c];
  g->color_patches_flags[GAIN] = USER_SELECTED;

  // Compute the RGB values after the CDL factors
  for(int c = 0; c < 3; ++c)
    RGB[c] = CDL(RGB[c], p->gain[CHANNEL_FACTOR], p->lift[CHANNEL_FACTOR] - 1.0f, 2.0f - p->gamma[CHANNEL_FACTOR]);

  // Compute the luminance of the average grey
  dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

  // Get the parameter
  for(int c = 0; c < 3; ++c)
    RGB[c] = (powf(XYZ[1], 1.0f/(2.0f - p->gamma[c+1])) - p->lift[c+1] + 1.0f) / MAX(RGB[c], 0.000001f);

  p->gain[CHANNEL_RED] = RGB[0];
  p->gain[CHANNEL_GREEN] = RGB[1];
  p->gain[CHANNEL_BLUE] = RGB[2];

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->gain_r, p->gain[CHANNEL_RED]);
  dt_bauhaus_slider_set(g->gain_g, p->gain[CHANNEL_GREEN]);
  dt_bauhaus_slider_set(g->gain_b, p->gain[CHANNEL_BLUE]);
  set_HSL_sliders(g->hue_gain, g->sat_gain, p->gain);
  DT_LEAVE_GUI_UPDATE();

  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_lift_auto(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_colorbalance_params_t *p = self->params;
  dt_iop_colorbalance_gui_data_t *g = self->gui_data;

  dt_aligned_pixel_t XYZ = { 0.0f };
  dt_Lab_to_XYZ((const float *)self->picked_color_min, XYZ);

  g->luma_patches[LIFT] = XYZ[1];
  g->luma_patches_flags[LIFT] = USER_SELECTED;

  dt_aligned_pixel_t RGB = { 0.0f };
  dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

  p->lift[CHANNEL_FACTOR] = -p->gain[CHANNEL_FACTOR] * XYZ[1] + 1.0f;

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->lift_factor, p->lift[CHANNEL_FACTOR]);
  DT_LEAVE_GUI_UPDATE();

  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_gamma_auto(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_colorbalance_params_t *p = self->params;
  dt_iop_colorbalance_gui_data_t *g = self->gui_data;

  dt_aligned_pixel_t XYZ = { 0.0f };
  dt_Lab_to_XYZ((const float *)self->picked_color, XYZ);

  g->luma_patches[GAMMA] = XYZ[1];
  g->luma_patches_flags[GAMMA] = USER_SELECTED;

  dt_aligned_pixel_t RGB = { 0.0f };
  dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

  p->gamma[CHANNEL_FACTOR]
      = 2.0f - logf(0.1842f) / logf(MAX(p->gain[CHANNEL_FACTOR] * XYZ[1] + p->lift[CHANNEL_FACTOR] - 1.0f, 0.000001f));

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->gamma_factor, p->gamma[CHANNEL_FACTOR]);
  DT_LEAVE_GUI_UPDATE();

  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_gain_auto(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_colorbalance_params_t *p = self->params;
  dt_iop_colorbalance_gui_data_t *g = self->gui_data;

  dt_aligned_pixel_t XYZ = { 0.0f };
  dt_Lab_to_XYZ((const float *)self->picked_color_max, XYZ);

  g->luma_patches[GAIN] = XYZ[1];
  g->luma_patches_flags[GAIN] = USER_SELECTED;

  dt_aligned_pixel_t RGB = { 0.0f };
  dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

  p->gain[CHANNEL_FACTOR] = p->lift[CHANNEL_FACTOR] / (XYZ[1]);

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->gain_factor, p->gain[CHANNEL_FACTOR]);
  DT_LEAVE_GUI_UPDATE();

  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_autocolor(dt_iop_module_t *self)
{
  dt_iop_colorbalance_params_t *p = self->params;
  dt_iop_colorbalance_gui_data_t *g = self->gui_data;

  if(g->color_patches_flags[GAIN] == INVALID || g->color_patches_flags[GAMMA] == INVALID
     || g->color_patches_flags[LIFT] == INVALID)
  {
    /*
     * Some color patches were not picked by the user. Take a
     * picture-wide patch for these.
     */
    dt_aligned_pixel_t XYZ = { 0.0f };
    dt_Lab_to_XYZ((const float *)self->picked_color, XYZ);
    dt_aligned_pixel_t RGB = { 0.0f };
    dt_XYZ_to_prophotorgb((const float *)XYZ, RGB);

    // Save the patch color for the optimization
    if(g->color_patches_flags[LIFT] == INVALID)
    {
      for(int c = 0; c < 3; c++) g->color_patches_lift[c] = RGB[c];
      g->color_patches_flags[LIFT] = AUTO_SELECTED;
    }
    if(g->color_patches_flags[GAMMA] == INVALID)
    {
      for(int c = 0; c < 3; c++) g->color_patches_gamma[c] = RGB[c];
      g->color_patches_flags[GAMMA] = AUTO_SELECTED;
    }
    if(g->color_patches_flags[GAIN] == INVALID)
    {
      for(int c = 0; c < 3; c++) g->color_patches_gain[c] = RGB[c];
      g->color_patches_flags[GAIN] = AUTO_SELECTED;
    }
  }

  dt_iop_color_picker_reset(self, TRUE);

  // Build the CDL-corrected samples (after the factors)
  dt_aligned_pixel_t samples_lift = { 0.f };
  dt_aligned_pixel_t samples_gamma = { 0.f };
  dt_aligned_pixel_t samples_gain = { 0.f };

  for(int c = 0; c < 3; ++c)
  {
    samples_lift[c] = CDL(g->color_patches_lift[c], p->gain[CHANNEL_FACTOR], p->lift[CHANNEL_FACTOR] - 1.0f, 2.0f - p->gamma[CHANNEL_FACTOR]);
    samples_gamma[c] = CDL(g->color_patches_gamma[c], p->gain[CHANNEL_FACTOR], p->lift[CHANNEL_FACTOR] - 1.0f, 2.0f - p->gamma[CHANNEL_FACTOR]);
    samples_gain[c] = CDL(g->color_patches_gain[c], p->gain[CHANNEL_FACTOR], p->lift[CHANNEL_FACTOR] - 1.0f, 2.0f - p->gamma[CHANNEL_FACTOR]);
  }

  // Get the average patches luma value (= neutral grey equivalents) after the CDL factors
  dt_aligned_pixel_t greys = { 0.0 };
  dt_aligned_pixel_t XYZ = { 0.0 };
  dt_prophotorgb_to_XYZ((const float *)samples_lift, (float *)XYZ);
  greys[0] = XYZ[1];
  dt_prophotorgb_to_XYZ((const float *)samples_gamma, (float *)XYZ);
  greys[1] = XYZ[1];
  dt_prophotorgb_to_XYZ((const float *)samples_gain, (float *)XYZ);
  greys[2] = XYZ[1];

  // Get the current params
  dt_aligned_pixel_t RGB_lift = { p->lift[CHANNEL_RED] - 1.0f, p->lift[CHANNEL_GREEN] - 1.0f, p->lift[CHANNEL_BLUE] - 1.0f };
  dt_aligned_pixel_t RGB_gamma = { p->gamma[CHANNEL_RED], p->gamma[CHANNEL_GREEN], p->gamma[CHANNEL_BLUE] };
  dt_aligned_pixel_t RGB_gain = { p->gain[CHANNEL_RED], p->gain[CHANNEL_GREEN], p->gain[CHANNEL_BLUE] };

  /** Optimization loop :
  * We try to find the CDL curves that neutralize the 3 input color patches, while not affecting the overall lightness.
  * But this is a non-linear overconstrained problem with tainted inputs, so the best we can do is a numerical optimization.
  * To do so, we compute each parameter of each RGB curve from the input color and the 2 other parameters.
  * Then, we loop over the previous optimization until the difference between 2 updates is insignificant.
  * This would need a proper stopping criterion based on convergence analysis, but it would be overkill here since
  * it should converge usually in 20 iterations, and maximum in 100.
  * Also, the convergence has not been proven formally.
  * For better color accuracy, we compute on luminance corrected RGB values (after the main factors corrections).
  * To avoid divergence, we constrain the parameters between +- 0.25 around the neutral value.
  * Experimentally, nothing good happens out of these bounds.
  */
  for(int runs = 0 ; runs < 1000 ; ++runs)
  {
    // compute RGB slope/gain (powf(XYZ[1], 1.0f/(2.0f - p->gamma[c+1])) - p->lift[c+1] + 1.0f) / MAX(RGB[c], 0.000001f);
    for(int c = 0; c < 3; ++c)
      RGB_gain[c] = CLAMP((powf(greys[GAIN], 1.0f / (2.0f - RGB_gamma[c])) - RGB_lift[c]) / MAX(samples_gain[c], 0.000001f), 0.75f, 1.25f);
    // compute RGB offset/lift powf(XYZ[1], 1.0f/(2.0f - p->gamma[c+1])) - RGB[c] * p->gain[c+1];
    for(int c = 0; c < 3; ++c)
      RGB_lift[c] = CLAMP(powf(greys[LIFT], 1.0f / (2.0f - RGB_gamma[c])) - samples_lift[c] * RGB_gain[c], -0.025f, 0.025f);
    // compute  power/gamma 2.0f - logf(0.1842f) / logf(MAX(p->gain[CHANNEL_FACTOR] * XYZ[1] + p->lift[CHANNEL_FACTOR] - 1.0f, 0.000001f));
    for(int c = 0; c < 3; ++c)
      RGB_gamma[c] = 2.0f - CLAMP(logf(MAX(greys[GAMMA], 0.000001f)) / logf(MAX(RGB_gain[c] * samples_gamma[c] + RGB_lift[c], 0.000001f)), 0.75f, 1.25f);
  }

  // save
  p->lift[CHANNEL_RED] = RGB_lift[0] + 1.0f;
  p->lift[CHANNEL_GREEN] = RGB_lift[1] + 1.0f;
  p->lift[CHANNEL_BLUE] = RGB_lift[2] + 1.0f;
  p->gamma[CHANNEL_RED] = RGB_gamma[0];
  p->gamma[CHANNEL_GREEN] = RGB_gamma[1];
  p->gamma[CHANNEL_BLUE] = RGB_gamma[2];
  p->gain[CHANNEL_RED] = RGB_gain[0];
  p->gain[CHANNEL_GREEN] = RGB_gain[1];
  p->gain[CHANNEL_BLUE] = RGB_gain[2];

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->lift_r, p->lift[CHANNEL_RED]);
  dt_bauhaus_slider_set(g->lift_g, p->lift[CHANNEL_GREEN]);
  dt_bauhaus_slider_set(g->lift_b, p->lift[CHANNEL_BLUE]);

  dt_bauhaus_slider_set(g->gamma_r, p->gamma[CHANNEL_RED]);
  dt_bauhaus_slider_set(g->gamma_g, p->gamma[CHANNEL_GREEN]);
  dt_bauhaus_slider_set(g->gamma_b, p->gamma[CHANNEL_BLUE]);

  dt_bauhaus_slider_set(g->gain_r, p->gain[CHANNEL_RED]);
  dt_bauhaus_slider_set(g->gain_g, p->gain[CHANNEL_GREEN]);
  dt_bauhaus_slider_set(g->gain_b, p->gain[CHANNEL_BLUE]);

  set_HSL_sliders(g->hue_lift, g->sat_lift, p->lift);
  set_HSL_sliders(g->hue_gamma, g->sat_gamma, p->gamma);
  set_HSL_sliders(g->hue_gain, g->sat_gain, p->gain);
  DT_LEAVE_GUI_UPDATE();

  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_autoluma(dt_iop_module_t *self)
{
  dt_iop_colorbalance_params_t *p = self->params;
  dt_iop_colorbalance_gui_data_t *g = self->gui_data;

  /*
   * If some luma patches were not picked by the user, take a
   * picture-wide patch for these.
   */
  if(g->luma_patches_flags[LIFT] == INVALID)
  {
    dt_aligned_pixel_t XYZ = { 0.0f };
    dt_Lab_to_XYZ((const float *)self->picked_color_min, XYZ);
    g->luma_patches[LIFT] = XYZ[1];
    g->luma_patches_flags[LIFT] = AUTO_SELECTED;
  }
  if(g->luma_patches_flags[GAMMA] == INVALID)
  {
    dt_aligned_pixel_t XYZ = { 0.0f };
    dt_Lab_to_XYZ((const float *)self->picked_color, XYZ);
    g->luma_patches[GAMMA] = XYZ[1];
    g->luma_patches_flags[GAMMA] = AUTO_SELECTED;
  }
  if(g->luma_patches_flags[GAIN] == INVALID)
  {
    dt_aligned_pixel_t XYZ = { 0.0f };
    dt_Lab_to_XYZ((const float *)self->picked_color_max, XYZ);
    g->luma_patches[GAIN] = XYZ[1];
    g->luma_patches_flags[GAIN] = AUTO_SELECTED;
  }

  dt_iop_color_picker_reset(self, TRUE);

  /** Optimization loop :
  * We try to find the CDL curves that neutralize the 3 input luma patches
  */
  for(int runs = 0 ; runs < 100 ; ++runs)
  {
    p->gain[CHANNEL_FACTOR] = CLAMP(p->lift[CHANNEL_FACTOR] / g->luma_patches[GAIN], 0.0f, 2.0f);
    p->lift[CHANNEL_FACTOR] = CLAMP(-p->gain[CHANNEL_FACTOR] * g->luma_patches[LIFT] + 1.0f, 0.0f, 2.0f);
    p->gamma[CHANNEL_FACTOR] = CLAMP(2.0f - logf(0.1842f) / logf(MAX(p->gain[CHANNEL_FACTOR] * g->luma_patches[GAMMA] + p->lift[CHANNEL_FACTOR] - 1.0f, 0.000001f)), 0.0f, 2.0f);
  }

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->lift_factor, p->lift[CHANNEL_FACTOR]);
  dt_bauhaus_slider_set(g->gamma_factor, p->gamma[CHANNEL_FACTOR]);
  dt_bauhaus_slider_set(g->gain_factor, p->gain[CHANNEL_FACTOR]);
  DT_LEAVE_GUI_UPDATE();

  dt_dev_add_history_item(darktable.develop, self, TRUE);
}
/* ---- end of copy ---- */

#undef dt_bauhaus_slider_set
#undef set_HSL_sliders
#undef dt_dev_add_history_item
#undef dt_iop_color_picker_reset
#pragma pop_macro("DT_GUARD_GUI_UPDATE")
#pragma pop_macro("DT_ENTER_GUI_UPDATE")
#pragma pop_macro("DT_LEAVE_GUI_UPDATE")

/* the panel's patches as the action passes them: {"luma": [3], "luma_flags": [3], "color_lift": [3],
 * "color_gamma": [3], "color_gain": [3], "color_flags": [3]}; flags 0 invalid, 1 picked by the user, 2 taken from
 * the whole area (desktop's _colorbalance_patch_t). Missing: desktop's gui_init (every flag invalid). */
static int _cb_read_floats(JsonObject *o, const char *k, float *v, const int n, const gboolean flags)
{
  if(!json_object_has_member(o, k)) return 0;
  JsonNode *node = json_object_get_member(o, k);
  JsonArray *arr = JSON_NODE_HOLDS_ARRAY(node) ? json_node_get_array(node) : NULL;
  if(!arr || (int)json_array_get_length(arr) != n) return dtb__err(DTB_E_ARG, "patches.%s: %d numbers", k, n);
  for(int i = 0; i < n; i++)
  {
    JsonNode *e = json_array_get_element(arr, i);
    if(!JSON_NODE_HOLDS_VALUE(e)) return dtb__err(DTB_E_ARG, "patches.%s[%d] is not a number", k, i);
    const double d = json_node_get_double(e);
    if(!isfinite(d) || (flags && d != 0 && d != 1 && d != 2)) return dtb__err(DTB_E_ARG, "patches.%s[%d] = %g", k, i, d);
    v[i] = (float)d;
  }
  return 0;
}

static int _cb_read_patches(JsonObject *a, dt_iop_colorbalance_gui_data_t *g)
{
  for(int k = 0; k < LEVELS; k++)
  {
    g->color_patches_flags[k] = INVALID;
    g->luma_patches_flags[k] = INVALID;
  }
  if(!a || !json_object_has_member(a, "patches")) return 0;
  JsonNode *pn = json_object_get_member(a, "patches");
  if(JSON_NODE_HOLDS_NULL(pn)) return 0;
  if(!JSON_NODE_HOLDS_OBJECT(pn)) return dtb__err(DTB_E_ARG, "patches is an object");
  JsonObject *o = json_node_get_object(pn);
  float lf[3] = { 0 }, cf[3] = { 0 };
  int r = _cb_read_floats(o, "luma", g->luma_patches, 3, FALSE);
  if(!r) r = _cb_read_floats(o, "luma_flags", lf, 3, TRUE);
  if(!r) r = _cb_read_floats(o, "color_lift", g->color_patches_lift, 3, FALSE);
  if(!r) r = _cb_read_floats(o, "color_gamma", g->color_patches_gamma, 3, FALSE);
  if(!r) r = _cb_read_floats(o, "color_gain", g->color_patches_gain, 3, FALSE);
  if(!r) r = _cb_read_floats(o, "color_flags", cf, 3, TRUE);
  if(r) return r;
  for(int k = 0; k < LEVELS; k++)
  {
    g->luma_patches_flags[k] = (_colorbalance_patch_t)(int)lf[k];
    g->color_patches_flags[k] = (_colorbalance_patch_t)(int)cf[k];
  }
  return 0;
}

static void _cb_floats(JsonBuilder *b, const char *k, const float *v, const int n)
{
  json_builder_set_member_name(b, k);
  json_builder_begin_array(b);
  for(int i = 0; i < n; i++) json_builder_add_double_value(b, v[i]);
  json_builder_end_array(b);
}

static void _cb_ints(JsonBuilder *b, const char *k, const _colorbalance_patch_t *v, const int n)
{
  json_builder_set_member_name(b, k);
  json_builder_begin_array(b);
  for(int i = 0; i < n; i++) json_builder_add_int_value(b, (int)v[i]);
  json_builder_end_array(b);
}

static void _cb_write_patches(JsonBuilder *b, const dt_iop_colorbalance_gui_data_t *g)
{
  json_builder_set_member_name(b, "patches");
  json_builder_begin_object(b);
  _cb_floats(b, "luma", g->luma_patches, 3);
  _cb_ints(b, "luma_flags", g->luma_patches_flags, 3);
  _cb_floats(b, "color_lift", g->color_patches_lift, 3);
  _cb_floats(b, "color_gamma", g->color_patches_gamma, 3);
  _cb_floats(b, "color_gain", g->color_patches_gain, 3);
  _cb_ints(b, "color_flags", g->color_patches_flags, 3);
  json_builder_end_object(b);
}

/* pick {which, area, patches?}: color_picker_apply of the picker [which] ("grey", "lift_factor", "gamma_factor",
 * "gain_factor", "lift_hue", "gamma_hue", "gain_hue": the neutralize pickers on the hue sliders, "optimize_luma",
 * "neutralize_colors") on the area; answers the parameters and the patches after it; one history item */
static int _act_colorbalance_pick(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  if(m->params_size != sizeof(dt_iop_colorbalance_params_t))
    return dtb__err(DTB_E_ENGINE, "colorbalance's parameters are %d bytes, the copy's %d (upstream changed?)",
                    m->params_size, (int)sizeof(dt_iop_colorbalance_params_t));
  static const char *const names[9] = { "grey", "lift_factor", "gamma_factor", "gain_factor", "lift_hue",
                                        "gamma_hue", "gain_hue", "optimize_luma", "neutralize_colors" };
  static void (*const fns[9])(dt_iop_module_t *) = { apply_autogrey, apply_lift_auto, apply_gamma_auto,
                                                     apply_gain_auto, apply_lift_neutralize, apply_gamma_neutralize,
                                                     apply_gain_neutralize, apply_autoluma, apply_autocolor };
  const char *which = _arg_s(a, "which", NULL);
  int w = -1;
  for(int k = 0; which && k < 9; k++)
    if(!strcmp(which, names[k])) w = k;
  if(w < 0)
    return dtb__err(DTB_E_ARG, "which: grey, lift_factor, gamma_factor, gain_factor, lift_hue, gamma_hue, gain_hue, "
                               "optimize_luma, neutralize_colors");
  dt_iop_colorbalance_gui_data_t g;
  memset(&g, 0, sizeof(g));
  int r = _cb_read_patches(a, &g);
  if(r) return r;
  float area[4];
  r = dtb__read_area(a, area);
  if(r) return r;
  dtb_pick_result_t pk;
  r = dtb__pick(m, area, FALSE, FALSE, NULL, &pk);
  if(r) return r;
  // desktop's pickers work in the module's colour space, Lab (default_colorspace)
  if(!pk.have[0] || pk.cst[0] != IOP_CS_LAB || pk.max[0][0] < pk.min[0][0])
    return dtb__err(DTB_E_ARG, "the area gives no Lab sample in colorbalance's input");
  dt_iop_colorbalance_params_t p;
  memcpy(&p, m->params, sizeof(p));
  dt_iop_module_t tmp = *m;
  tmp.params = (dt_iop_params_t *)&p;
  tmp.gui_data = (dt_iop_gui_data_t *)&g;
  for(int c = 0; c < 4; c++)
  {
    tmp.picked_color[c] = pk.mean[0][c];
    tmp.picked_color_min[c] = pk.min[0][c];
    tmp.picked_color_max[c] = pk.max[0][c];
  }
  fns[w](&tmp);
  const gboolean changed = memcmp(&p, m->params, sizeof(p)) != 0;
  _commit(m, &p);
  static const char *const paths[16] = { "lift[0]", "lift[1]", "lift[2]", "lift[3]", "gamma[0]", "gamma[1]",
                                         "gamma[2]", "gamma[3]", "gain[0]", "gain[1]", "gain[2]", "gain[3]",
                                         "grey", "saturation", "contrast", "saturation_out" };
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "picked");
  dtb__pick_json(b, &pk);
  _values(b, m, &p, paths, 16);
  _cb_write_patches(b, &g);
  json_builder_set_member_name(b, "changed");
  json_builder_add_boolean_value(b, changed);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* ================================================================== */
/* spektrafilm: the pre-compression boost and the output scale pickers */

/* ---- copied verbatim from src/iop/spektrafilm.c ---- */
static float _solve_boost_for_lightness(const sf_sim_t *sim,
                                        const float rgb[3],
                                        const float target_L)
{
  float lo = 0.5f, hi = 4.0f; /* the slider's own $MIN / $MAX */
  if(sf_sim_probe_lightness(sim, rgb, lo) >= target_L) return lo;
  if(sf_sim_probe_lightness(sim, rgb, hi) <= target_L) return hi;
  for(int i = 0; i < 20; i++)
  {
    const float mid = sqrtf(lo * hi);
    if(sf_sim_probe_lightness(sim, rgb, mid) < target_L) lo = mid;
    else hi = mid;
  }
  return sqrtf(lo * hi);
}

static float _solve_scale_for_lightness(const sf_sim_t *sim,
                                        const float rgb[3],
                                        const float target_L)
{
  const float L1 = sf_sim_probe_lightness_scale(sim, rgb, 1.0f);
  if(!(L1 > 1e-6f)) return 4.0f; /* black sample: nothing to scale toward the target */
  const float ratio = target_L / L1;
  /* fminf/fmaxf rather than a clamp macro: a non-finite ratio settles on the
     minimum here instead of passing through. */
  return fminf(fmaxf(ratio * ratio * ratio, 0.5f), 4.0f); /* the slider's own $MIN / $MAX */
}
/* ---- end of copy ---- */

/* The film simulation: desktop's color_picker_apply builds one with the module's own _ensure_sim from the current
 * parameters and the pipe's working profile. The module builds exactly that sim for its pipe piece (process():
 * _ensure_sim(d, work_profile), d->p = the committed parameters; the output gains enter no table, _apply_output_gain
 * writes them into the cached sim): the bridge uses the piece's sim after a render in which the module ran, rather
 * than a copy of _ensure_sim and the pack loading behind it (about 700 lines). spektrafilm.c's
 * dt_iop_spektrafilm_data_t starts with the parameters, then its lock, then the sim; the parameters' size is the
 * module's params_size, so the offsets follow from C's layout rules (checked: the piece's parameters equal the
 * module's). */
typedef struct _sf_head_t
{
  dt_pthread_mutex_t lock;
  sf_sim_t *sim;
} _sf_head_t;

typedef struct _sf_piece_t
{
  dt_dev_pixelpipe_iop_t *piece;
} _sf_piece_t;

static void _sf_piece_fn(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in,
                         const dt_iop_roi_t *roi_in, void *user)
{
  ((_sf_piece_t *)user)->piece = piece;
}

/* pick {which: "boost" | "scale", area}: color_picker_apply for the pre-compression boost or the output scale (the
 * brightest picked value aimed at lightness 0.97 or 0.995); one history item */
static int _act_spektrafilm_pick(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  const char *which = _arg_s(a, "which", NULL);
  if(!which || (strcmp(which, "boost") && strcmp(which, "scale"))) return dtb__err(DTB_E_ARG, "which: boost or scale");
  const gboolean is_scale = !strcmp(which, "scale");
  const char *path = is_scale ? "output_scale" : "output_luminance_boost";
  if(!_ffield(m, m->params, path)) return dtb__err(DTB_E_ENGINE, "spektrafilm has no %s (upstream changed?)", path);
  float area[4];
  int r = dtb__read_area(a, area);
  if(r) return r;
  dtb_pick_result_t pk;
  r = dtb__pick(m, area, FALSE, FALSE, NULL, &pk);
  if(r) return r;
  // desktop: "if(self->picked_color_max[0] < self->picked_color_min[0]) return;"
  if(!pk.have[0] || pk.max[0][0] < pk.min[0][0]) return dtb__err(DTB_E_ARG, "the area gives no sample in spektrafilm's input");
  // a render in which the module runs with the current parameters (its sim is then current)
  _sf_piece_t sp = { NULL };
  r = dtb__module_input(m, _sf_piece_fn, &sp);
  if(r) return r;
  if(!sp.piece || !sp.piece->data) return dtb__err(DTB_E_ENGINE, "spektrafilm did not run");
  if(memcmp(sp.piece->data, m->params, m->params_size))
    return dtb__err(DTB_E_ENGINE, "spektrafilm's pipe data does not start with its parameters (upstream changed?)");
  const size_t al = _Alignof(_sf_head_t);
  _sf_head_t *head = (_sf_head_t *)((char *)sp.piece->data + (((size_t)m->params_size + al - 1) / al) * al);
  dt_pthread_mutex_lock(&head->lock);
  const sf_sim_t *sim = head->sim;
  if(!sim)
  {
    dt_pthread_mutex_unlock(&head->lock);
    return dtb__err(DTB_E_STATE, "spektrafilm has no film simulation (its data pack is missing?)");
  }
  const float rgb_max[3] = { pk.max[0][0], pk.max[0][1], pk.max[0][2] };
  const float target_L = is_scale ? 0.995f : 0.97f;
  const float solved = is_scale ? _solve_scale_for_lightness(sim, rgb_max, target_L)
                                : _solve_boost_for_lightness(sim, rgb_max, target_L);
  // what the picked value gives with the solved number (the boost probe; the scale's at the solved scale)
  const float reached = is_scale ? sf_sim_probe_lightness_scale(sim, rgb_max, solved)
                                 : sf_sim_probe_lightness(sim, rgb_max, solved);
  dt_pthread_mutex_unlock(&head->lock);
  void *params = dtb__memdup(m->params, m->params_size);
  *_ffield(m, params, path) = solved;
  const gboolean changed = memcmp(params, m->params, m->params_size) != 0;
  _commit(m, params);
  const char *paths[1] = { path };
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "picked");
  dtb__pick_json(b, &pk);
  _values(b, m, params, paths, 1);
  json_builder_set_member_name(b, "target_lightness");
  json_builder_add_double_value(b, target_L);
  json_builder_set_member_name(b, "reached_lightness");
  json_builder_add_double_value(b, reached);
  json_builder_set_member_name(b, "changed");
  json_builder_add_boolean_value(b, changed);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  g_free(params);
  return DTB_OK;
}

/* ================================================================== */
/* graduated density: the filter line on the photo (item 2)            */

/* ---- copied verbatim from src/iop/graduatednd.c ---- */
static int _set_grad_from_points(
	dt_iop_module_t *self,
        const float xa,
        const float ya,
        const float xb,
        const float yb,
        float *rotation,
        float *offset)
{
  // we want absolute positions
  float wd, ht;
  dt_dev_get_preview_size(self->dev, &wd, &ht);
  float pts[4]
      = { xa * wd, ya * ht,
          xb * wd, yb * ht };
  dt_dev_distort_backtransform_plus(self->dev, self->dev->preview_pipe, self->iop_order, DT_DEV_TRANSFORM_DIR_FORW_EXCL, pts, 2);
  const dt_dev_pixelpipe_iop_t *piece = dt_dev_distort_get_iop_pipe(self->dev, self->dev->preview_pipe, self);
  pts[0] /= (float)piece->buf_out.width;
  pts[2] /= (float)piece->buf_out.width;
  pts[1] /= (float)piece->buf_out.height;
  pts[3] /= (float)piece->buf_out.height;

  // we first need to find the rotation angle
  // weird dichotomic solution : we may use something more cool ...
  float v1 = -M_PI_F;
  float v2 = M_PI_F;
  float sinv, cosv, r1, r2, v, r;

  sinv = sinf(v1), cosv = cosf(v1);
  r1 = pts[1] * cosv - pts[0] * sinv + pts[2] * sinv - pts[3] * cosv;

  // we search v2 so r2 as not the same sign as r1
  const float pas = M_PI_F / 16.f;

  do
  {
    v2 += pas;
    sinv = sinf(v2), cosv = cosf(v2);
    r2 = pts[1] * cosv - pts[0] * sinv + pts[2] * sinv - pts[3] * cosv;
    if(r1 * r2 < 0) break;
  } while(v2 <= M_PI_F);

  if(v2 == M_PI_F) return 9;

  // set precision for the iterative check
  const float eps = .0001f;

  int iter = 0;
  do
  {
    v = (v1 + v2) / 2.0f;
    sinv = sinf(v), cosv = cosf(v);
    r = pts[1] * cosv - pts[0] * sinv + pts[2] * sinv - pts[3] * cosv;

    if(r < eps && r > -eps) break;

    if(r * r2 < 0)
      v1 = v;
    else
    {
      r2 = r;
      v2 = v;
    }

  } while(iter++ < 1000);

  if(iter >= 1000) return 8; // generally in less than 20 iterations all is good, so we are over conservative

  // be careful to the gnd direction

  const float diff_x = pts[2] - pts[0];

  if(diff_x > eps)
  {
    if(v >=  M_PI_2f) v -= M_PI_F;
    if(v <  -M_PI_2f) v += M_PI_F;
  }
  else if(diff_x < -eps)
  {
    if(v <  M_PI_2f && v >= 0) v -= M_PI_F;
    if(v > -M_PI_2f && v < 0)  v += M_PI_F;
  }
  else // let's pretend that we are at PI/2
  {
    const float diff_y = pts[3] - pts[1];
    if(diff_y <= 0.0f) v = -M_PI_2f;
    else               v = M_PI_2f;
  }

  *rotation = rad2degf(-v);

  // and now we go for the offset (more easy)
  sinv = sinf(v);
  cosv = cosf(v);
  const float ofs = (-2.0f * sinv * pts[0]) + sinv - cosv + 1.0f + (2.0f * cosv * pts[1]);

  *offset = ofs * 50.0f;

  return 1;
}

static int _set_points_from_grad(
	dt_iop_module_t *self,
        float *xa,
        float *ya,
        float *xb,
        float *yb,
        const float rotation,
        const float offset)
{
  // we get the extremities of the line
  const float v = deg2radf(-rotation);
  const float sinv = sinf(v);
  dt_boundingbox_t pts;

  dt_dev_pixelpipe_iop_t *piece = dt_dev_distort_get_iop_pipe(self->dev, self->dev->preview_pipe, self);
  if(!piece) return 0;
  const float wp = piece->buf_out.width, hp = piece->buf_out.height;

  // if sinv=0 then this is just the offset

  if(sinv == 0.0f) // horizontal
  {
    if(rotation == 0.0f)
    {
      pts[0] = wp * 0.1f;
      pts[2] = wp * 0.9f;
      pts[1] = pts[3] = hp * offset / 100.0f;
    }
    else
    {
      pts[2] = wp * 0.1f;
      pts[0] = wp * 0.9f;
      pts[1] = pts[3] = hp * (1.0f - offset / 100.0f);
    }
  }
  else if(fabsf(sinv) == 1) // vertical
  {
    if(rotation == 90)
    {
      pts[0] = pts[2] = wp * offset / 100.0f;
      pts[3] = hp * 0.1f;
      pts[1] = hp * 0.9f;
    }
    else
    {
      pts[0] = pts[2] = wp * (1.0f - offset / 100.0f);
      pts[1] = hp * 0.1f;
      pts[3] = hp * 0.9f;
    }
  }
  else
  {
    // otherwise we determine the extremities
    const float cosv = cosf(v);
    float xx1 = (sinv - cosv + 1.0f - offset / 50.0f) * wp * 0.5f / sinv;
    float xx2 = (sinv + cosv + 1.0f - offset / 50.0f) * wp * 0.5f / sinv;
    float yy1 = 0.0f;
    float yy2 = hp;
    const float a = hp / (xx2 - xx1);
    const float b = -xx1 * a;

    // now ensure that the line isn't outside image borders
    if(xx2 > wp)
    {
      yy2 = a * wp + b;
      xx2 = wp;
    }
    if(xx2 < 0)
    {
      yy2 = b;
      xx2 = 0;
    }
    if(xx1 > wp)
    {
      yy1 = a * wp + b;
      xx1 = wp;
    }
    if(xx1 < 0)
    {
      yy1 = b;
      xx1 = 0;
    }

    // we want extremities not to be on image border
    xx2 -= (xx2 - xx1) * 0.1f;
    xx1 += (xx2 - xx1) * 0.1f;
    yy2 -= (yy2 - yy1) * 0.1f;
    yy1 += (yy2 - yy1) * 0.1f;

    if(rotation < 90.0f && rotation > -90.0f)
    {
      // we want xa < xb
      if(xx1 < xx2)
      {
        pts[0] = xx1;
        pts[1] = yy1;
        pts[2] = xx2;
        pts[3] = yy2;
      }
      else
      {
        pts[2] = xx1;
        pts[3] = yy1;
        pts[0] = xx2;
        pts[1] = yy2;
      }
    }
    else
    {
      // we want xb < xa
      if(xx2 < xx1)
      {
        pts[0] = xx1;
        pts[1] = yy1;
        pts[2] = xx2;
        pts[3] = yy2;
      }
      else
      {
        pts[2] = xx1;
        pts[3] = yy1;
        pts[0] = xx2;
        pts[1] = yy2;
      }
    }
  }
  // now we want that points to take care of distort modules

  if(!dt_dev_distort_transform_plus(self->dev, self->dev->preview_pipe, self->iop_order, DT_DEV_TRANSFORM_DIR_FORW_EXCL, pts, 2))
    return 0;
  float wd, ht;
  dt_dev_get_preview_size(self->dev, &wd, &ht);
  *xa = pts[0] / wd;
  *ya = pts[1] / ht;
  *xb = pts[2] / wd;
  *yb = pts[3] / ht;
  return 1;
}
/* ---- end of copy ---- */

/* the two functions read desktop's preview pipe (self->dev->preview_pipe): during a call it is the bridge's */
static int _grad_pipe(dt_iop_module_t *m, dtb_pipe_t **pp, dt_dev_pixelpipe_t **old)
{
  const int r = dtb__pipe_ready(FALSE, pp);
  if(r) return r;
  *old = m->dev->preview_pipe;
  m->dev->preview_pipe = &(*pp)->pipe;
  return 0;
}

static void _grad_points_json(JsonBuilder *b, const gboolean ok, const float *pts)
{
  json_builder_set_member_name(b, "line");
  if(!ok)
  {
    json_builder_add_null_value(b);
    return;
  }
  json_builder_begin_array(b);
  for(int k = 0; k < 4; k++) json_builder_add_double_value(b, pts[k]);
  json_builder_end_array(b);
}

/* get_line: the line desktop draws for the current rotation and offset (gui_post_expose: _set_points_from_grad):
 * [xa, ya, xb, yb] in the processed picture, normalised (0..1); a is the end the arrow starts from */
static int _act_grad_get_line(dt_iop_module_t *m, JsonObject *a, char **res)
{
  float *rot = _ffield(m, m->params, "rotation"), *ofs = _ffield(m, m->params, "offset");
  if(!rot || !ofs) return dtb__err(DTB_E_ENGINE, "graduatednd has no rotation or offset (upstream changed?)");
  dtb_pipe_t *pp = NULL;
  dt_dev_pixelpipe_t *old = NULL;
  int r = _grad_pipe(m, &pp, &old);
  if(r) return r;
  float pts[4] = { 0 };
  const gboolean ok = _set_points_from_grad(m, &pts[0], &pts[1], &pts[2], &pts[3], *rot, *ofs);
  m->dev->preview_pipe = old;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  _grad_points_json(b, ok, pts);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* set_line {line: [xa, ya, xb, yb], whole?}: button_released after a drag: rotation and offset from the line's two
 * ends (_set_grad_from_points); whole (the line moved as a whole, desktop's dragging 3) keeps the rotation. One
 * history item; answers the parameters and the line desktop then draws */
static int _act_grad_set_line(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  JsonNode *ln = a && json_object_has_member(a, "line") ? json_object_get_member(a, "line") : NULL;
  JsonArray *la = ln && JSON_NODE_HOLDS_ARRAY(ln) ? json_node_get_array(ln) : NULL;
  if(!la || json_array_get_length(la) != 4) return dtb__err(DTB_E_ARG, "line: [xa, ya, xb, yb]");
  float in[4];
  for(int k = 0; k < 4; k++)
  {
    JsonNode *e = json_array_get_element(la, k);
    if(!JSON_NODE_HOLDS_VALUE(e) || !isfinite(json_node_get_double(e))) return dtb__err(DTB_E_ARG, "line[%d] is not a number", k);
    in[k] = (float)json_node_get_double(e);
  }
  const gboolean whole = a && json_object_has_member(a, "whole") && json_object_get_boolean_member(a, "whole");
  void *params = dtb__memdup(m->params, m->params_size);
  float *rot = _ffield(m, params, "rotation"), *ofs = _ffield(m, params, "offset");
  if(!rot || !ofs) { g_free(params); return dtb__err(DTB_E_ENGINE, "graduatednd has no rotation or offset (upstream changed?)"); }
  dtb_pipe_t *pp = NULL;
  dt_dev_pixelpipe_t *old = NULL;
  int r = _grad_pipe(m, &pp, &old);
  if(r) { g_free(params); return r; }
  // button_released
  float rr = 0.0, o = 0.0;
  const int found = _set_grad_from_points(m, in[0], in[1], in[2], in[3], &rr, &o);
  if(whole) rr = *rot;
  *rot = rr;
  *ofs = o;
  m->dev->preview_pipe = old;
  const gboolean changed = memcmp(params, m->params, m->params_size) != 0;
  _commit(m, params);
  g_free(params);
  // the line as desktop draws it next (gui_post_expose)
  float pts[4] = { 0 };
  r = _grad_pipe(m, &pp, &old);
  const gboolean ok = !r && _set_points_from_grad(m, &pts[0], &pts[1], &pts[2], &pts[3],
                                                  *_ffield(m, m->params, "rotation"), *_ffield(m, m->params, "offset"));
  if(!r) m->dev->preview_pipe = old;
  static const char *const paths[2] = { "rotation", "offset" };
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  _values(b, m, m->params, paths, 2);
  _grad_points_json(b, ok, pts);
  json_builder_set_member_name(b, "solved");
  json_builder_add_int_value(b, found);
  json_builder_set_member_name(b, "changed");
  json_builder_add_boolean_value(b, changed);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* ================================================================== */
/* brief P9c: colour zones' histogram behind its graph                 */

typedef struct _module_hist_t
{
  uint32_t *histogram;
  uint32_t histogram_max[4];
  uint32_t bins, pixels;
  gboolean done;
} _module_hist_t;

/* the histogram the pipe collects for the module (pixelpipe_hb.c _histogram_collect: its input, its histogram_cst,
 * 256 bins), what colorzones.c _area_draw_callback draws from self->histogram */
static void _module_hist_fn(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in,
                            const dt_iop_roi_t *roi_in, void *user)
{
  _module_hist_t *a = user;
  dt_dev_histogram_stats_t saved = piece->histogram_stats;
  _histogram_collect(piece, in, roi_in, &a->histogram, a->histogram_max);
  a->pixels = piece->histogram_stats.pixels;
  a->bins = piece->histogram_stats.bins_count;
  piece->histogram_stats = saved;
  a->done = a->histogram != NULL;
}

static int _act_module_histogram(dt_iop_module_t *m, JsonObject *a, char **res)
{
  (void)a;
  _module_hist_t st = { 0 };
  int r = dtb__module_input(m, _module_hist_fn, &st);
  if(r) { dt_free_align(st.histogram); return r; }
  if(!st.done) return dtb__err(DTB_E_ENGINE, "%s did not run", m->op);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "bins");
  json_builder_add_int_value(b, st.bins);
  json_builder_set_member_name(b, "colorspace");
  json_builder_add_string_value(b, m->histogram_cst == IOP_CS_LCH ? "LCh" : m->histogram_cst == IOP_CS_LAB ? "Lab" : "RGB");
  // four values per bin, as self->histogram: one array per channel
  json_builder_set_member_name(b, "counts");
  json_builder_begin_array(b);
  for(int c = 0; c < 4; c++)
  {
    json_builder_begin_array(b);
    for(uint32_t k = 0; k < st.bins; k++) json_builder_add_int_value(b, st.histogram[4 * k + c]);
    json_builder_end_array(b);
  }
  json_builder_end_array(b);
  json_builder_set_member_name(b, "max");
  json_builder_begin_array(b);
  for(int c = 0; c < 4; c++) json_builder_add_int_value(b, st.histogram_max[c]);
  json_builder_end_array(b);
  json_builder_set_member_name(b, "pixels");
  json_builder_add_int_value(b, st.pixels);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  dt_free_align(st.histogram);
  return DTB_OK;
}

/* 1 = no such action here */
int dtb__module_action_p6g(dt_iop_module_t *m, const char *action, JsonObject *args, char **result)
{
  if(dt_iop_module_is(m, "levels") && !strcmp(action, "auto")) return _act_levels_auto(m, args, result);
  if(dt_iop_module_is(m, "basicadj") && !strcmp(action, "auto")) return _act_basicadj_auto(m, args, result);
  if(dt_iop_module_is(m, "colorharmonizer") && !strcmp(action, "analyze")) return _act_colorharmonizer_analyze(m, args, result);
  if(dt_iop_module_is(m, "colorharmonizer") && !strcmp(action, "to_vectorscope")) return _act_colorharmonizer_to_vectorscope(m, result);
  if(dt_iop_module_is(m, "colorharmonizer") && !strcmp(action, "from_vectorscope")) return _act_colorharmonizer_from_vectorscope(m, args, result);
  if(dt_iop_module_is(m, "colorbalance") && !strcmp(action, "pick")) return _act_colorbalance_pick(m, args, result);
  if(dt_iop_module_is(m, "spektrafilm") && !strcmp(action, "pick")) return _act_spektrafilm_pick(m, args, result);
  if(dt_iop_module_is(m, "graduatednd") && !strcmp(action, "get_line")) return _act_grad_get_line(m, args, result);
  if(dt_iop_module_is(m, "graduatednd") && !strcmp(action, "set_line")) return _act_grad_set_line(m, args, result);
  if(dt_iop_module_is(m, "colorzones") && !strcmp(action, "histogram")) return _act_module_histogram(m, args, result);
  return 1;
}
