// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * darktable 5.8 "external raster masks" (src/iop/rasterfile.c): the module's
 * two buttons, which desktop builds in gui_init and the bridge never runs.
 *
 *   import    {path}  desktop's "import..." (_import_file): any PNG or PFM
 *                     reduced to gray with the module's channel mode
 *                     (_read_rasterfile, copied below), stored as an entry of
 *                     the image's .dtdata sidecar ("<image>.dtdata", beside
 *                     the photo, dt_dtdata_path), the entry written into the
 *                     params (_params_from_ref), one history item.
 *                     The bridge runs darktable with write_sidecar_files=never
 *                     because it writes XMPs itself, so dt_dtdata_enabled() is
 *                     FALSE and dt_dtdata_write_gray() would refuse: the
 *                     bridge resolves the same path and calls
 *                     dt_dtdata_file_write_gray(), which is what
 *                     dt_dtdata_write_gray() does when sidecars are on. The
 *                     root-folder mode (_select_folder_file) is desktop's
 *                     fallback with sidecars off and is not offered.
 *   vectorize {}      desktop's "vectorize" (_vectorize_button_clicked): the
 *                     mask traced into path forms (ras2forms, threshold 0.6,
 *                     the image's crop), added to the mask manager, one masks
 *                     history item; answers the count
 *   info      {}      what _update_info shows: source, entry, size, present
 */

#include "dtb_internal.h"

#include <string.h>
#include <png.h>

#include "common/dtdata.h"
#include "common/pfm.h"
#include "common/ras2vect.h"
#include "control/control.h"
#include "develop/imageop_math.h"
#include "develop/masks.h"
#include "imageio/imageio_png.h"

#define X58_SET_THRESHOLD 0.6f  // rasterfile.c SET_THRESHOLD

/* rasterfile.c dt_iop_rasterfile_mode_t (values only) */
#define DT_RASTERFILE_MODE_RED 1
#define DT_RASTERFILE_MODE_GREEN 2
#define DT_RASTERFILE_MODE_BLUE 4
typedef int dt_iop_rasterfile_mode_t;

/* rasterfile.c _read_rasterfile, verbatim (it is static there) */
static float *_read_rasterfile(char *filename,
                               const dt_iop_rasterfile_mode_t mode,
                               int *swidth,
                               int *sheight,
                               int *sbpc)
{
  *swidth = 0;
  *sheight = 0;
  if(sbpc) *sbpc = 8;
  if(!filename || filename[0] == 0) return NULL;

  const char *extension = g_strrstr(filename, ".");
  const gboolean is_png = extension && !g_ascii_strcasecmp(extension, ".png");

  if(is_png)
  {
    dt_imageio_png_t png;
    if(!dt_imageio_png_read_header(filename, &png))
    {
      dt_print(DT_DEBUG_ALWAYS, "failed to read PNG header from '%s'", filename ? filename : "???");
      dt_control_log(_("can't read raster mask file '%s'"), filename ? filename : "???");
      return NULL;
    }

    const size_t rowbytes = png_get_rowbytes(png.png_ptr, png.info_ptr);
    uint8_t *buf = dt_alloc_aligned((size_t)png.height * rowbytes);
    if(!buf)
    {
      fclose(png.f);
      png_destroy_read_struct(&png.png_ptr, &png.info_ptr, NULL);
      dt_print(DT_DEBUG_ALWAYS, "can't read raster mask file '%s'", filename ? filename : "???");
      dt_control_log(_("can't read raster mask file '%s'"), filename ? filename : "???");
      return NULL;
    }

    if(!dt_imageio_png_read_image(&png, buf))
    {
      dt_free_align(buf);
      dt_print(DT_DEBUG_ALWAYS, "can't read raster mask file '%s'", filename ? filename : "???");
      dt_control_log(_("can't read raster mask file '%s'"), filename ? filename : "???");
      return NULL;
    }

    const int width = png.width;
    const int height = png.height;
    float *mask = dt_iop_image_alloc(width, height, 1);
    if(!mask)
    {
      dt_free_align(buf);
      dt_print(DT_DEBUG_ALWAYS, "can't read raster mask file '%s'", filename ? filename : "???");
      dt_control_log(_("can't read raster mask file '%s'"), filename ? filename : "???");
      return NULL;
    }

    if(png.bit_depth < 16)
    {
      const float normalizer = 1.0f / 255.0f;
      DT_OMP_FOR()
      for(size_t k = 0; k < (size_t)width * height; k++)
      {
        const size_t base = 3 * k;
        float val = 0.0f;
        if(mode & DT_RASTERFILE_MODE_RED)   val = MAX(val, buf[base] * normalizer);
        if(mode & DT_RASTERFILE_MODE_GREEN) val = MAX(val, buf[base + 1] * normalizer);
        if(mode & DT_RASTERFILE_MODE_BLUE)  val = MAX(val, buf[base + 2] * normalizer);
        mask[k] = CLIP(val);
      }
    }
    else
    {
      const float normalizer = 1.0f / 65535.0f;
      DT_OMP_FOR()
      for(size_t k = 0; k < (size_t)width * height; k++)
      {
        const size_t base = 6 * k;
        const float red = (buf[base] * 256.0f + buf[base + 1]) * normalizer;
        const float green = (buf[base + 2] * 256.0f + buf[base + 3]) * normalizer;
        const float blue = (buf[base + 4] * 256.0f + buf[base + 5]) * normalizer;
        float val = 0.0f;
        if(mode & DT_RASTERFILE_MODE_RED)   val = MAX(val, red);
        if(mode & DT_RASTERFILE_MODE_GREEN) val = MAX(val, green);
        if(mode & DT_RASTERFILE_MODE_BLUE)  val = MAX(val, blue);
        mask[k] = CLIP(val);
      }
    }

    dt_free_align(buf);
    *swidth = width;
    *sheight = height;
    if(sbpc) *sbpc = png.bit_depth == 16 ? 16 : 8;
    return mask;
  }

  int width, height, channels, error = 0;
  float *image = dt_read_pfm(filename, &error, &width, &height, &channels, 3);
  float *mask = dt_iop_image_alloc(width, height, 1);
  if(!image || !mask)
  {
    dt_print(DT_DEBUG_ALWAYS,
             "can't read raster mask file '%s'", filename ? filename : "???");
    dt_control_log(_("can't read raster mask file '%s'"), filename ? filename : "???");

    dt_free_align(image);
    dt_free_align(mask);
    return NULL;
  }

  DT_OMP_FOR()
  for(size_t k = 0; k < (size_t)width * height; k++)
  {
    float val = 0.0f;
    if(mode & DT_RASTERFILE_MODE_RED)   val = MAX(val, image[k*3]);
    if(mode & DT_RASTERFILE_MODE_GREEN) val = MAX(val, image[k*3+1]);
    if(mode & DT_RASTERFILE_MODE_BLUE)  val = MAX(val, image[k*3+2]);
    mask[k] = CLIP(val);
  }

  *swidth = width;
  *sheight = height;
  if(sbpc) *sbpc = 16;
  dt_free_align(image);
  return mask;
}

/* a field of params by name: its address, NULL (and an error set) when the
 * module's layout is not the one this file knows */
static void *_field(dt_iop_module_t *m, void *params, const char *name, const dt_introspection_type_t type,
                    size_t *size)
{
  dtb_field_ref_t f;
  if(dtb__field_resolve(m, params, name, &f) || f.f->header.type != type)
  {
    dtb__err(DTB_E_ENGINE, "rasterfile has no %s (upstream changed?)", name);
    return NULL;
  }
  if(size) *size = f.f->header.size;
  return f.p;
}

typedef struct x58_src_t
{
  int *mode;
  char *path, *file, *entry, *producer;
  size_t path_n, file_n, entry_n, producer_n;
  int *kind, *origin, *width, *height, *bpc;
} x58_src_t;

static int _resolve(dt_iop_module_t *m, void *params, x58_src_t *s)
{
  const dt_introspection_type_t I = DT_INTROSPECTION_TYPE_INT;
  // the char arrays (ARRAY of CHAR): their address and size
  dtb_field_ref_t f;
  struct { const char *n; char **p; size_t *sz; } arr[] = {
    { "path", &s->path, &s->path_n }, { "file", &s->file, &s->file_n },
    { "entry", &s->entry, &s->entry_n }, { "entry_producer", &s->producer, &s->producer_n },
  };
  for(size_t i = 0; i < G_N_ELEMENTS(arr); i++)
  {
    if(dtb__field_resolve(m, params, arr[i].n, &f))
      return dtb__err(DTB_E_ENGINE, "rasterfile has no %s (upstream changed?)", arr[i].n);
    if(f.f->header.type != DT_INTROSPECTION_TYPE_ARRAY)
      return dtb__err(DTB_E_ENGINE, "rasterfile %s is not a text field (upstream changed?)", arr[i].n);
    *arr[i].p = (char *)f.p;
    *arr[i].sz = f.f->header.size;
  }
  if(dtb__field_resolve(m, params, "mode", &f))
    return dtb__err(DTB_E_ENGINE, "rasterfile has no mode (upstream changed?)");
  s->mode = (int *)f.p;
  if(!(s->kind = _field(m, params, "entry_kind", I, NULL))) return DTB_E_ENGINE;
  if(!(s->origin = _field(m, params, "entry_origin", I, NULL))) return DTB_E_ENGINE;
  if(!(s->width = _field(m, params, "entry_width", I, NULL))) return DTB_E_ENGINE;
  if(!(s->height = _field(m, params, "entry_height", I, NULL))) return DTB_E_ENGINE;
  if(!(s->bpc = _field(m, params, "entry_bpc", I, NULL))) return DTB_E_ENGINE;
  return DTB_OK;
}

static void _ref_from(const x58_src_t *s, dt_dtdata_ref_t *ref)
{
  memset(ref, 0, sizeof(*ref));
  g_strlcpy(ref->entry, s->entry, MIN(sizeof(ref->entry), s->entry_n + 1));
  ref->kind = *s->kind;
  ref->origin = *s->origin;
  ref->width = *s->width;
  ref->height = *s->height;
  ref->bpc = *s->bpc;
  g_strlcpy(ref->producer, s->producer, MIN(sizeof(ref->producer), s->producer_n + 1));
}

/* the folder file of a v1 edit (commit_params: path / file, not terminated) */
static gchar *_folder_file(const x58_src_t *s)
{
  if(!s->path[0] || !s->file[0]) return NULL;
  gchar *path = g_strndup(s->path, s->path_n);
  gchar *file = g_strndup(s->file, s->file_n);
  gchar *full = g_build_filename(path, file, NULL);
  g_free(path);
  g_free(file);
  return full;
}

static int _act_import(dt_iop_module_t *m, JsonObject *a, char **res)
{
  NEED_WRITABLE();
  const char *path = json_object_has_member(a, "path") ? json_object_get_string_member(a, "path") : NULL;
  if(!path || !path[0]) return dtb__err(DTB_E_TYPE, "import takes {path}");
  const char *ext = strrchr(path, '.');
  if(!ext || (g_ascii_strcasecmp(ext, ".png") && g_ascii_strcasecmp(ext, ".pfm")))
    return dtb__err(DTB_E_ARG, "a raster mask is a PNG or PFM file: %s", path);
  if(!g_file_test(path, G_FILE_TEST_IS_REGULAR)) return dtb__err(DTB_E_IO, "cannot read %s", path);

  void *params = dtb__memdup(m->params, m->params_size);
  x58_src_t s;
  int r = _resolve(m, params, &s);
  char side[PATH_MAX] = { 0 };
  if(!r)
  {
    dt_dtdata_path(dtb_S.imgid, side, sizeof(side));
    if(!side[0]) r = dtb__err(DTB_E_IO, "this photo has no place for a .dtdata sidecar");
  }
  float *mask = NULL;
  int width = 0, height = 0, bpc = 8;
  if(!r)
  {
    gchar *fn = g_strdup(path);
    mask = _read_rasterfile(fn, *s.mode, &width, &height, &bpc);
    g_free(fn);
    if(!mask) r = dtb__err(DTB_E_IO, "can't read raster mask file '%s'", path);
  }
  dt_dtdata_ref_t ref;
  if(!r && !dt_dtdata_file_write_gray(side, DT_DTDATA_KIND_MASK, DT_DTDATA_ORIGIN_AUTHORITATIVE, "rasterfile import",
                                      mask, width, height, bpc, &ref))
    r = dtb__err(DTB_E_IO, "cannot write the raster mask sidecar %s", side);
  dt_free_align(mask);
  if(!r)
  {
    // _params_from_ref: a sidecar entry replaces a folder file
    memset(s.entry, 0, s.entry_n);
    memcpy(s.entry, ref.entry, MIN(s.entry_n, sizeof(ref.entry)));
    *s.kind = ref.kind;
    *s.origin = ref.origin;
    *s.width = ref.width;
    *s.height = ref.height;
    *s.bpc = ref.bpc;
    memset(s.producer, 0, s.producer_n);
    memcpy(s.producer, ref.producer, MIN(s.producer_n, sizeof(ref.producer)));
    memset(s.path, 0, s.path_n);
    memset(s.file, 0, s.file_n);
    dtb__change_begin(DTB_CHANGE_OTHER, m);
    memcpy(m->params, params, m->params_size);
    dtb__history_add(m, TRUE);
    dtb__change_end(DTB_CHANGE_OTHER, m);
    gchar *e = g_strndup(ref.entry, sizeof(ref.entry));
    JsonBuilder *b = json_builder_new();
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "entry");
    json_builder_add_string_value(b, e);
    json_builder_set_member_name(b, "width");
    json_builder_add_int_value(b, width);
    json_builder_set_member_name(b, "height");
    json_builder_add_int_value(b, height);
    json_builder_set_member_name(b, "bpc");
    json_builder_add_int_value(b, bpc);
    json_builder_set_member_name(b, "sidecar");
    json_builder_add_string_value(b, side);
    json_builder_end_object(b);
    *res = dtb__json_finish(b);
    g_free(e);
  }
  g_free(params);
  return r;
}

/* the mask the module would read (_get_rasterfile_mask without the cache) */
static float *_read_source(dt_iop_module_t *m, const x58_src_t *s, int *w, int *h)
{
  *w = *h = 0;
  if(s->entry[0])
  {
    dt_dtdata_ref_t ref;
    _ref_from(s, &ref);
    return dt_dtdata_read_gray(dtb_S.imgid, &ref, w, h);
  }
  gchar *full = _folder_file(s);
  float *mask = full ? _read_rasterfile(full, *s->mode, w, h, NULL) : NULL;
  g_free(full);
  return mask;
}

static int _act_vectorize(dt_iop_module_t *m, char **res)
{
  NEED_WRITABLE();
  x58_src_t s;
  int r = _resolve(m, m->params, &s);
  if(r) return r;
  if(!s.entry[0] && !(s.path[0] && s.file[0])) return dtb__err(DTB_E_STATE, "no mask imported");
  int w = 0, h = 0;
  float *mask = _read_source(m, &s, &w, &h);
  if(!mask) return dtb__err(DTB_E_IO, "the raster mask could not be read");
  GList *forms = ras2forms(mask, w, h, &dtb_S.dev.image_storage, X58_SET_THRESHOLD, 0, 0.0, NULL);
  dt_free_align(mask);
  const int nbform = g_list_length(forms);
  if(nbform > 0)
  {
    // dt_masks_register_forms: into the mask manager, one masks history item
    dt_iop_module_t *mm = dtb__find("mask_manager", 0);
    dtb__change_begin(DTB_CHANGE_OTHER, NULL);
    dt_pthread_mutex_lock(&dtb_S.dev.history_mutex);
    for(GList *l = forms; l; l = g_list_next(l))
      dtb_S.dev.forms = g_list_append(dtb_S.dev.forms, l->data);
    if(mm) dt_dev_add_masks_history_item_ext(&dtb_S.dev, mm, FALSE, TRUE);
    dt_pthread_mutex_unlock(&dtb_S.dev.history_mutex);
    dtb__pipes_dirty(DT_DEV_PIPE_SYNCH);
    dtb__change_end(DTB_CHANGE_OTHER, NULL);
  }
  GString *ids = g_string_new("");
  for(GList *l = forms; l; l = g_list_next(l))
    g_string_append_printf(ids, "%s%d", l == forms ? "" : ",", ((dt_masks_form_t *)l->data)->formid);
  g_list_free(forms);
  *res = g_strdup_printf("{\"count\": %d, \"ids\": [%s]}", nbform, ids->str);
  g_string_free(ids, TRUE);
  return DTB_OK;
}

static int _act_info(dt_iop_module_t *m, char **res)
{
  NEED_SESSION();
  x58_src_t s;
  const int r = _resolve(m, m->params, &s);
  if(r) return r;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "source");
  if(s.entry[0])
  {
    gchar *e = g_strndup(s.entry, s.entry_n);
    GList *entries = dt_dtdata_list_entries(dtb_S.imgid);
    const gboolean present = g_list_find_custom(entries, e, (GCompareFunc)g_strcmp0) != NULL;
    g_list_free_full(entries, g_free);
    json_builder_add_string_value(b, "sidecar");
    json_builder_set_member_name(b, "entry");
    json_builder_add_string_value(b, e);
    json_builder_set_member_name(b, "width");
    json_builder_add_int_value(b, *s.width);
    json_builder_set_member_name(b, "height");
    json_builder_add_int_value(b, *s.height);
    json_builder_set_member_name(b, "present");
    json_builder_add_boolean_value(b, present);
    g_free(e);
  }
  else if(s.path[0] && s.file[0])
  {
    gchar *full = _folder_file(&s);
    json_builder_add_string_value(b, "folder");
    json_builder_set_member_name(b, "file");
    gchar *f = g_strndup(s.file, s.file_n);
    json_builder_add_string_value(b, f);
    g_free(f);
    json_builder_set_member_name(b, "present");
    json_builder_add_boolean_value(b, g_file_test(full, G_FILE_TEST_IS_REGULAR));
    g_free(full);
  }
  else
    json_builder_add_string_value(b, "none");
  char side[PATH_MAX] = { 0 };
  dt_dtdata_path(dtb_S.imgid, side, sizeof(side));
  json_builder_set_member_name(b, "sidecar");
  json_builder_add_string_value(b, side);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

int dtb__module_action_x58(dt_iop_module_t *m, const char *action, JsonObject *args, char **result)
{
  if(!dt_iop_module_is(m, "rasterfile")) return 1;
  if(!strcmp(action, "import")) return _act_import(m, args, result);
  if(!strcmp(action, "vectorize")) return _act_vectorize(m, result);
  if(!strcmp(action, "info")) return _act_info(m, result);
  return dtb__err(DTB_E_NOT_FOUND, "rasterfile has no action '%s'", action);
}
