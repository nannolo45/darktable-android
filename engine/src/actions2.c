// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: module actions added by P1b (docs/design/engine-api.md
 * section 5.4; the calls P2j's report, section 6, waits for):
 *   colorin: list_profiles
 *   colorin, colorout: user_profiles (brief X7: the user's ICC files)
 *   colorout: list_profiles (brief X7)
 *   borders: set_aspect {aspect}
 *   lens:    use_latest_md
 * (denoiseprofile's "current", white balance's tuning and preset position
 * and the lenses' apertures extend existing actions in actions.c.)
 *
 * Why module actions and not a "write unchecked" flag on param_set: the
 * values desktop writes outside a field's limits are fixed values of one
 * callback each; an action writes exactly those and nothing else, while a
 * flag would open every field to any value.
 */
#include "dtb_internal.h"

#include "common/colorspaces.h"
#include "common/file_location.h"
#include "common/image_cache.h"
#include "common/utility.h"

#include <lcms2.h>

#include <strings.h>

// the camera matrices colorin.c lists (static tables, included the way
// iop/colorin.c includes them)
#include "common/colormatrices.c"

static int _need_writable2(void)
{
  if(dtb_S.read_only)
    return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  return DTB_OK;
}

static void _commit2(dt_iop_module_t *m, const void *params)
{
  dtb__change_begin(DTB_CHANGE_OTHER, m);
  memcpy(m->params, params, m->params_size);
  dtb__history_add(m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, m);
}

/* ------------------------------------------------------------------ */
/* colorin                                                            */

static void _profile_entry(JsonBuilder *b, dt_introspection_field_t *type_field, const char *kind,
                           const dt_colorspaces_color_profile_type_t type, const char *filename, const char *name,
                           const gboolean current)
{
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "kind");
  json_builder_add_string_value(b, kind);
  json_builder_set_member_name(b, "type");
  const char *tn = dt_introspection_get_enum_name(type_field, type);
  if(tn) json_builder_add_string_value(b, tn);
  else json_builder_add_int_value(b, type);
  json_builder_set_member_name(b, "filename");
  json_builder_add_string_value(b, filename ? filename : "");
  json_builder_set_member_name(b, "name");
  gchar *v = g_utf8_make_valid(name ? name : "", -1);
  json_builder_add_string_value(b, v);
  g_free(v);
  json_builder_set_member_name(b, "current");
  json_builder_add_boolean_value(b, current);
  json_builder_end_object(b);
}

static gboolean _same_profile(const int type, const char *filename, const int ptype, const char *pfile)
{
  if(type != ptype) return FALSE;
  // only file profiles are told apart by their file
  if(type == DT_COLORSPACE_FILE) return !strcmp(filename ? filename : "", pfile ? pfile : "");
  return TRUE;
}

static gint _by_out_pos(gconstpointer a, gconstpointer b)
{
  return ((const dt_colorspaces_color_profile_t *)a)->out_pos - ((const dt_colorspaces_color_profile_t *)b)->out_pos;
}

static int _act_user_profiles(char **res);

static int _act_colorin(dt_iop_module_t *m, const char *action, JsonObject *a, char **res)
{
  (void)a;
  if(!strcmp(action, "user_profiles")) return _act_user_profiles(res);
  if(strcmp(action, "list_profiles")) return dtb__err(DTB_E_NOT_FOUND, "colorin has no action '%s'", action);
  int r = dtb__full_pipe();  // the image's matrices are known once it is loaded
  if(r) return r;
  dtb_field_ref_t rt, rf, rtw, rfw;
  if(dtb__field_resolve(m, m->params, "type", &rt) || dtb__field_resolve(m, m->params, "filename", &rf)
     || dtb__field_resolve(m, m->params, "type_work", &rtw) || dtb__field_resolve(m, m->params, "filename_work", &rfw))
    return dtb__err(DTB_E_ENGINE, "colorin parameters not found (upstream changed?)");
  const int cur_type = *(const int *)rt.p, cur_work = *(const int *)rtw.p;
  const char *cur_file = (const char *)rf.p, *cur_wfile = (const char *)rfw.p;

  const dt_image_t *img = dt_image_cache_get(dtb_S.imgid, 'r');
  if(!img) return dtb__err(DTB_E_ENGINE, "image not in cache");
  const gboolean has_icc = img->profile != NULL;
  const gboolean has_dng_look = img->profile_hsm_data != NULL;
  dt_image_cache_read_release(img);
  const dt_image_t *st = &dtb_S.dev.image_storage;

  // update_profile_list() (iop/colorin.c): the image's own profiles first
  int types[8], n = 0;
  if(has_icc) types[n++] = DT_COLORSPACE_EMBEDDED_ICC;
  if(dt_is_valid_colormatrix(st->d65_color_matrix[0]))
  {
    types[n++] = DT_COLORSPACE_EMBEDDED_MATRIX;
    if(!dt_is_valid_colormatrix(st->dng_forward_matrix[0]) && has_dng_look) types[n++] = DT_COLORSPACE_DNG_LOOK;
  }
  if(dt_is_valid_colormatrix(st->dng_forward_matrix[0])) types[n++] = DT_COLORSPACE_FORWARD_MATRIX;
  if(dt_is_valid_colormatrix(st->adobe_XYZ_to_CAM[0][0]) && !(st->flags & DT_IMAGE_4BAYER))
    types[n++] = DT_COLORSPACE_STANDARD_MATRIX;
  for(int k = 0; k < dt_profiled_colormatrix_cnt; k++)
    if(!strcasecmp(st->camera_makermodel, dt_profiled_colormatrices[k].makermodel))
    {
      types[n++] = DT_COLORSPACE_ENHANCED_MATRIX;
      break;
    }
  for(int k = 0; k < dt_vendor_colormatrix_cnt; k++)
    if(!strcmp(st->camera_makermodel, dt_vendor_colormatrices[k].makermodel))
    {
      types[n++] = DT_COLORSPACE_VENDOR_MATRIX;
      break;
    }
  for(int k = 0; k < dt_alternate_colormatrix_cnt; k++)
    if(!strcmp(st->camera_makermodel, dt_alternate_colormatrices[k].makermodel))
    {
      types[n++] = DT_COLORSPACE_ALTERNATE_MATRIX;
      break;
    }

  JsonBuilder *b = json_builder_new();
  json_builder_begin_array(b);
  gboolean found_in = FALSE, found_work = FALSE;
  for(int i = 0; i < n; i++)
  {
    const gboolean cur = !found_in && _same_profile(cur_type, cur_file, types[i], "");
    found_in |= cur;
    _profile_entry(b, rt.f, "input", types[i], "", dt_colorspaces_get_name(types[i], ""), cur);
  }
  for(GList *l = darktable.color_profiles->profiles; l; l = g_list_next(l))
  {
    const dt_colorspaces_color_profile_t *p = l->data;
    if(p->in_pos < 0) continue;
    const gboolean cur = !found_in && _same_profile(cur_type, cur_file, p->type, p->filename);
    found_in |= cur;
    _profile_entry(b, rt.f, "input", p->type, p->filename, p->name, cur);
  }
  for(GList *l = darktable.color_profiles->profiles; l; l = g_list_next(l))
  {
    const dt_colorspaces_color_profile_t *p = l->data;
    if(p->work_pos < 0) continue;
    const gboolean cur = !found_work && _same_profile(cur_work, cur_wfile, p->type, p->filename);
    found_work |= cur;
    _profile_entry(b, rtw.f, "work", p->type, p->filename, p->name, cur);
  }
  json_builder_end_array(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* ------------------------------------------------------------------ */
/* brief X7: the user's ICC files                                     */

// the highest position of each list (dt_colorspaces_init counts them up)
static void _max_pos(int *in, int *out, int *work, int *cat)
{
  *in = *out = *work = *cat = -1;
  for(GList *l = darktable.color_profiles->profiles; l; l = g_list_next(l))
  {
    const dt_colorspaces_color_profile_t *p = l->data;
    *in = MAX(*in, p->in_pos);
    *out = MAX(*out, p->out_pos);
    *work = MAX(*work, p->work_pos);
    *cat = MAX(*cat, p->category_pos);
  }
}

static const dt_colorspaces_color_profile_t *_listed_file(const char *filename, const gboolean output)
{
  for(GList *l = darktable.color_profiles->profiles; l; l = g_list_next(l))
  {
    const dt_colorspaces_color_profile_t *p = l->data;
    if(p->type == DT_COLORSPACE_FILE && !strcmp(p->filename, filename) && (output ? p->out_pos : p->in_pos) >= 0) return p;
  }
  return NULL;
}

/* One folder of <configdir>/color: each .icc / .icm file is listed; one the
 * profile lists lack is added as load_profile_from_dir and
 * dt_colorspaces_init add it at start (common/colorspaces.c): an input file
 * after the last input profile; an output file after the last output
 * profile and, when it is a matrix profile, after the last working and
 * category profile. Grey profiles (which darktable converts at start) and
 * unreadable files are listed with loaded false. */
static void _user_folder(JsonBuilder *b, const char *configdir, const char *sub, int *added)
{
  const gboolean output = !strcmp(sub, "out");
  gchar *dirname = g_build_filename(configdir, "color", sub, NULL);
  g_mkdir_with_parents(dirname, 0700);
  GDir *dir = g_dir_open(dirname, 0, NULL);
  GList *names = NULL;
  const gchar *d;
  while(dir && (d = g_dir_read_name(dir)))
  {
    const char *dot = strrchr(d, '.');
    if(dot && (!g_ascii_strcasecmp(dot, ".icc") || !g_ascii_strcasecmp(dot, ".icm"))) names = g_list_prepend(names, g_strdup(d));
  }
  if(dir) g_dir_close(dir);
  names = g_list_sort(names, (GCompareFunc)g_strcmp0);
  const char *lang = getenv("LANG");
  if(!lang || strlen(lang) < 5) lang = "en_US";
  for(GList *l = names; l; l = g_list_next(l))
  {
    gchar *filename = g_build_filename(dirname, (const char *)l->data, NULL);
    const dt_colorspaces_color_profile_t *have = _listed_file(filename, output);
    gboolean loaded = have != NULL, work = have && have->work_pos >= 0;
    char name[512] = { 0 };
    const char *why = "";
    if(have)
      g_strlcpy(name, have->name, sizeof(name));
    else
    {
      size_t end = 0;
      char *icc = dt_read_file(filename, &end);
      cmsHPROFILE prof = icc ? cmsOpenProfileFromMem(icc, end) : NULL;
      free(icc);
      if(!prof)
        why = "not an ICC profile";
      else if(cmsGetColorSpace(prof) != cmsSigRgbData)
      {
        why = cmsGetColorSpace(prof) == cmsSigGrayData ? "grey profile: listed after the app restarts" : "not an RGB profile";
        cmsCloseProfile(prof);
      }
      else
      {
        dt_colorspaces_color_profile_t *p = calloc(1, sizeof(dt_colorspaces_color_profile_t));
        int in_pos, out_pos, work_pos, cat_pos;
        _max_pos(&in_pos, &out_pos, &work_pos, &cat_pos);
        dt_colorspaces_get_profile_name(prof, lang, lang + 3, p->name, sizeof(p->name));
        g_strlcpy(p->filename, filename, sizeof(p->filename));
        p->type = DT_COLORSPACE_FILE;
        p->profile = prof;
        p->in_pos = p->out_pos = p->work_pos = p->category_pos = -1;
        if(output)
        {
          const gboolean matrix = dt_colorspaces_get_matrix_from_output_profile(prof, NULL, NULL, NULL, NULL, 0) == 0
                                  && dt_colorspaces_get_matrix_from_input_profile(prof, NULL, NULL, NULL, NULL, 0) == 0;
          p->out_pos = out_pos + 1;
          p->display = p->display2 = TRUE;
          if(matrix)
          {
            p->category_pos = cat_pos + 1;
            p->work_pos = work_pos + 1;
          }
        }
        else
          p->in_pos = in_pos + 1;
        darktable.color_profiles->profiles = g_list_append(darktable.color_profiles->profiles, p);
        g_strlcpy(name, p->name, sizeof(name));
        loaded = TRUE;
        work = p->work_pos >= 0;
        (*added)++;
      }
    }
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "kind");
    json_builder_add_string_value(b, output ? "output" : "input");
    json_builder_set_member_name(b, "file");
    json_builder_add_string_value(b, (const char *)l->data);
    json_builder_set_member_name(b, "filename");
    json_builder_add_string_value(b, filename);
    json_builder_set_member_name(b, "name");
    gchar *v = g_utf8_make_valid(name, -1);
    json_builder_add_string_value(b, v);
    g_free(v);
    json_builder_set_member_name(b, "loaded");
    json_builder_add_boolean_value(b, loaded);
    json_builder_set_member_name(b, "working");
    json_builder_add_boolean_value(b, work);
    json_builder_set_member_name(b, "reason");
    json_builder_add_string_value(b, why);
    json_builder_end_object(b);
    g_free(filename);
  }
  g_list_free_full(names, g_free);
  g_free(dirname);
}

static int _act_user_profiles(char **res)
{
  char configdir[PATH_MAX] = { 0 };
  dt_loc_get_user_config_dir(configdir, sizeof(configdir));
  int added = 0;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "files");
  json_builder_begin_array(b);
  _user_folder(b, configdir, "in", &added);
  _user_folder(b, configdir, "out", &added);
  json_builder_end_array(b);
  json_builder_set_member_name(b, "added");
  json_builder_add_int_value(b, added);
  gchar *fi = g_build_filename(configdir, "color", "in", NULL);
  gchar *fo = g_build_filename(configdir, "color", "out", NULL);
  json_builder_set_member_name(b, "folder_in");
  json_builder_add_string_value(b, fi);
  json_builder_set_member_name(b, "folder_out");
  json_builder_add_string_value(b, fo);
  g_free(fi);
  g_free(fo);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* colorout's export profile list (colorout.c gui_init: the profiles with
 * an output position, in that order), the current one marked */
static int _act_colorout(dt_iop_module_t *m, const char *action, JsonObject *a, char **res)
{
  (void)a;
  if(!strcmp(action, "user_profiles")) return _act_user_profiles(res);
  if(strcmp(action, "list_profiles")) return dtb__err(DTB_E_NOT_FOUND, "colorout has no action '%s'", action);
  dtb_field_ref_t rt, rf;
  if(dtb__field_resolve(m, m->params, "type", &rt) || dtb__field_resolve(m, m->params, "filename", &rf))
    return dtb__err(DTB_E_ENGINE, "colorout parameters not found (upstream changed?)");
  const int cur_type = *(const int *)rt.p;
  const char *cur_file = (const char *)rf.p;
  GList *sorted = NULL;
  for(GList *l = darktable.color_profiles->profiles; l; l = g_list_next(l))
    if(((const dt_colorspaces_color_profile_t *)l->data)->out_pos >= 0) sorted = g_list_prepend(sorted, l->data);
  sorted = g_list_sort(sorted, _by_out_pos);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_array(b);
  gboolean found = FALSE;
  for(GList *l = sorted; l; l = g_list_next(l))
  {
    const dt_colorspaces_color_profile_t *p = l->data;
    const gboolean cur = !found && _same_profile(cur_type, cur_file, p->type, p->filename);
    found |= cur;
    _profile_entry(b, rt.f, "output", p->type, p->filename, p->name, cur);
  }
  json_builder_end_array(b);
  g_list_free(sorted);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* ------------------------------------------------------------------ */
/* borders (framing)                                                  */

static int _act_borders(dt_iop_module_t *m, const char *action, JsonObject *a, char **res)
{
  if(strcmp(action, "set_aspect")) return dtb__err(DTB_E_NOT_FOUND, "borders has no action '%s'", action);
  if(_need_writable2()) return DTB_E_READ_ONLY;
  JsonNode *v = a ? json_object_get_member(a, "aspect") : NULL;
  if(!v || JSON_NODE_TYPE(v) != JSON_NODE_VALUE
     || (json_node_get_value_type(v) != G_TYPE_DOUBLE && json_node_get_value_type(v) != G_TYPE_INT64))
    return dtb__err(DTB_E_TYPE, "set_aspect takes {aspect: number}");
  const double aspect = json_node_get_double(v);
  void *tmp = dtb__memdup(m->params, m->params_size);
  dtb_field_ref_t r;
  if(dtb__field_resolve(m, tmp, "aspect", &r) || r.f->header.type != DT_INTROSPECTION_TYPE_FLOAT)
  {
    g_free(tmp);
    return dtb__err(DTB_E_ENGINE, "borders has no float 'aspect' (upstream changed?)");
  }
  // iop/borders.c _aspect_ratios[]: DT_IOP_BORDERS_ASPECT_IMAGE_VALUE (0)
  // and DT_IOP_BORDERS_ASPECT_CONSTANT_VALUE (-1) are written by its list,
  // outside the field's $MIN 1 .. $MAX 3
  if(aspect != 0.0 && aspect != -1.0 && (aspect < r.f->Float.Min || aspect > r.f->Float.Max))
  {
    g_free(tmp);
    return dtb__err(DTB_E_RANGE, "aspect %g: 0 (image), -1 (constant border) or %g..%g", aspect,
                    (double)r.f->Float.Min, (double)r.f->Float.Max);
  }
  *(float *)r.p = (float)aspect;
  _commit2(m, tmp);
  g_free(tmp);
  *res = g_strdup("{}");
  return DTB_OK;
}

/* ------------------------------------------------------------------ */
/* lens: "use latest algorithm"                                       */

static int _act_lens_md(dt_iop_module_t *m, char **res)
{
  if(_need_writable2()) return DTB_E_READ_ONLY;
  void *tmp = dtb__memdup(m->params, m->params_size);
  dtb_field_ref_t rv, rs;
  if(dtb__field_resolve(m, tmp, "md_version", &rv) || rv.f->header.type != DT_INTROSPECTION_TYPE_ENUM
     || dtb__field_resolve(m, tmp, "scale_md_v1", &rs) || rs.f->header.type != DT_INTROSPECTION_TYPE_FLOAT)
  {
    g_free(tmp);
    return dtb__err(DTB_E_ENGINE, "lens has no md_version / scale_md_v1 (upstream changed?)");
  }
  int v2 = -1;
  for(dt_introspection_type_enum_tuple_t *t = rv.f->Enum.values; t && t->name; t++)
    if(!strcmp(t->name, "DT_IOP_LENS_EMBEDDED_METADATA_VERSION_2")) v2 = t->value;
  if(v2 < 0)
  {
    g_free(tmp);
    return dtb__err(DTB_E_ENGINE, "lens has no DT_IOP_LENS_EMBEDDED_METADATA_VERSION_2 (upstream changed?)");
  }
  // _use_latest_md_algo_callback() (iop/lens.cc)
  *(int *)rv.p = v2;
  *(float *)rs.p = 0.0f;
  _commit2(m, tmp);
  g_free(tmp);
  *res = g_strdup("{}");
  return DTB_OK;
}

/* the actions of this file; DTB_E_NOT_FOUND + 1 when it has none for the
 * module, so actions.c tries its own */
int dtb__module_action2(dt_iop_module_t *m, const char *action, JsonObject *args, char **result)
{
  if(dt_iop_module_is(m, "colorin")) return _act_colorin(m, action, args, result);
  if(dt_iop_module_is(m, "colorout")) return _act_colorout(m, action, args, result);
  if(dt_iop_module_is(m, "borders")) return _act_borders(m, action, args, result);
  if(dt_iop_module_is(m, "lens") && !strcmp(action, "use_latest_md")) return _act_lens_md(m, result);
  return 1;
}
