// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P11e, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p10b.c.
 *
 *   p11eworkflow <raw> <xmp> <outdir>  C67: dtb_workflow_set, darktable's
 *                                      "auto-apply pixel workflow defaults":
 *                                      an unknown value is refused; a photo
 *                                      opened without an edit starts with
 *                                      filmic rgb after "scene-referred
 *                                      (filmic)" and with sigmoid after
 *                                      "scene-referred (sigmoid)"; "" is
 *                                      darktable's default (sigmoid)
 */

/* enabled state of the first instance of [op]; -1 when it is not in the pipe */
static int p11e_on(const char *op)
{
  int en = -1;
  if(!module_info(op, 0, NULL, NULL, 0, &en)) return -1;
  return en;
}

static int p11e_open_fresh(const char *raw, const char *outdir, const char *name)
{
  char *x = path_join(outdir, name);
  unlink(x);
  const int r = dtb_open(raw, x);
  g_free(x);
  return r;
}

static int cmd_p11eworkflow(const char *raw, const char *xmp, const char *outdir)
{
  (void)xmp;
  CHECK(dtb_workflow_set("scene-referred (Filmic)") == DTB_E_ARG, "a misspelt workflow was taken");
  CHECK(dtb_workflow_set("filmic") == DTB_E_ARG, "a short name was taken");

  MUST(dtb_workflow_set("scene-referred (filmic)"));
  MUST(p11e_open_fresh(raw, outdir, "p11e_filmic.xmp"));
  const int f_filmic = p11e_on("filmicrgb"), f_sigmoid = p11e_on("sigmoid");
  fprintf(stdout, "RESULT filmic workflow: filmicrgb=%d sigmoid=%d\n", f_filmic, f_sigmoid);
  CHECK(f_filmic == 1 && f_sigmoid != 1, "filmic workflow: filmicrgb %d, sigmoid %d", f_filmic, f_sigmoid);
  MUST(dtb_close());

  MUST(dtb_workflow_set("scene-referred (sigmoid)"));
  MUST(p11e_open_fresh(raw, outdir, "p11e_sigmoid.xmp"));
  const int s_filmic = p11e_on("filmicrgb"), s_sigmoid = p11e_on("sigmoid");
  fprintf(stdout, "RESULT sigmoid workflow: filmicrgb=%d sigmoid=%d\n", s_filmic, s_sigmoid);
  CHECK(s_sigmoid == 1 && s_filmic != 1, "sigmoid workflow: filmicrgb %d, sigmoid %d", s_filmic, s_sigmoid);
  MUST(dtb_close());

  MUST(dtb_workflow_set("scene-referred (filmic)"));
  MUST(dtb_workflow_set(""));
  MUST(p11e_open_fresh(raw, outdir, "p11e_default.xmp"));
  const int d_sigmoid = p11e_on("sigmoid");
  CHECK(d_sigmoid == 1, "\"\" is not darktable's default: sigmoid %d", d_sigmoid);
  MUST(dtb_close());
  return g_fail;
}
