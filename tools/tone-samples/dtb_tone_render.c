// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Brief P13b-3: one photo as a pixel workflow starts it, through the bridge
 * (dtbridge.h only): a new photo with no edit, that workflow's auto-applied
 * defaults and nothing else, exported as an sRGB JPEG without metadata.
 *
 *   dtb_tone_render <darktable prefix> <work dir> <raw> <workflow>
 *                   <long edge px> <jpeg quality> <out.jpg>
 *
 * <workflow> is a PixelWorkflow value, spelt as darktable stores it:
 * "scene-referred (sigmoid)", "scene-referred (filmic)", "scene-referred
 * (AgX)", "scene-referred (spektrafilm)", "display-referred (legacy)", "none".
 * <work dir> gets darktable's configuration and cache; use an empty one per
 * run. A sidecar <raw>.xmp must not exist (it would be an edit): refused.
 * Prints the modules that are on, for the record. Exit status 0 = written.
 * tools/tone-samples/render.sh builds and runs this.
 */
#include "dtbridge.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

static char *join(const char *a, const char *b)
{
  char *s = malloc(strlen(a) + strlen(b) + 2);
  sprintf(s, "%s/%s", a, b);
  return s;
}

static int fail(const char *what, int rc)
{
  fprintf(stderr, "dtb_tone_render: %s failed (%d): %s\n", what, rc, dtb_last_error() ? dtb_last_error() : "");
  return 1;
}

int main(int argc, char **argv)
{
  if(argc != 8)
  {
    fprintf(stderr, "usage: dtb_tone_render <darktable prefix> <work dir> <raw> <workflow> <long edge> <quality> <out.jpg>\n");
    return 2;
  }
  const char *prefix = argv[1], *work = argv[2], *raw = argv[3], *workflow = argv[4], *out = argv[7];
  const int edge = atoi(argv[5]), quality = atoi(argv[6]);
  if(edge < 16 || edge > 20000 || quality < 1 || quality > 100)
  {
    fprintf(stderr, "dtb_tone_render: long edge 16..20000, quality 1..100\n");
    return 2;
  }
  char *sidecar = malloc(strlen(raw) + 5);
  sprintf(sidecar, "%s.xmp", raw);
  if(access(sidecar, F_OK) == 0)
  {
    fprintf(stderr, "dtb_tone_render: %s exists; the photo must have no edit\n", sidecar);
    return 2;
  }

  mkdir(work, 0700);
  char *configdir = join(work, "config"), *cachedir = join(work, "cache"), *tmpdir = join(work, "tmp");
  mkdir(configdir, 0700);
  mkdir(tmpdir, 0700);
  const dtb_paths_t paths = { configdir, cachedir, join(prefix, "share/darktable"), join(prefix, "lib/darktable"),
                              tmpdir, ":memory:" };
  int rc = dtb_init(&paths, 0);
  if(rc != DTB_OK) return fail("dtb_init", rc);
  rc = dtb_workflow_set(workflow);
  if(rc != DTB_OK) return fail("dtb_workflow_set", rc);
  rc = dtb_open(raw, NULL);
  if(rc != DTB_OK) return fail("dtb_open", rc);

  char *json = NULL;
  if(dtb_image_info(&json) == DTB_OK && json)
  {
    printf("image_info %s\n", json);
    dtb_free(json);
  }
  json = NULL;
  if(dtb_history(&json) == DTB_OK && json)
  {
    printf("history %s\n", json);
    dtb_free(json);
  }

  char options[256];
  snprintf(options, sizeof(options),
           "{\"format\":\"jpeg\",\"quality\":%d,\"max_width\":%d,\"max_height\":%d,\"profile\":\"srgb\","
           "\"high_quality\":true,\"metadata_flags\":0}",
           quality, edge, edge);
  rc = dtb_export(out, options);
  if(rc != DTB_OK) return fail("dtb_export", rc);
  printf("written %s workflow \"%s\" options %s\n", out, workflow, options);
  dtb_close();
  dtb_shutdown();
  return 0;
}
