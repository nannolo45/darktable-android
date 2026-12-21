// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of the 5.8 parity work (gap list), part of the test driver: dtb_test.c includes this file after
 * dtb_test_aitab.c.
 *
 *   x10filmic <raw> <xmp> <outdir>  C89: filmic rgb's curve graph (module action "curve", desktop's "look only"
 *              view): 256 points inside 0..1, non-decreasing, five nodes on the curve, latitude inside the nodes'
 *              range, no history written, a higher contrast steeper around the grey node.
 */

static int x10_points(char *json, double *xs, double *ys, double nodes[5][2], double lat[2], int *clamped)
{
  JsonNode *n = jparse_owned(json); // frees json
  JsonObject *o = json_node_get_object(n);
  JsonArray *a = json_object_get_array_member(o, "points");
  const int count = (int)json_array_get_length(a);
  for(int k = 0; k < count && k < 256; k++)
  {
    JsonArray *p = json_array_get_array_element(a, k);
    xs[k] = json_array_get_double_element(p, 0);
    ys[k] = json_array_get_double_element(p, 1);
  }
  JsonArray *nd = json_object_get_array_member(o, "nodes");
  for(int k = 0; k < 5 && k < (int)json_array_get_length(nd); k++)
  {
    nodes[k][0] = json_array_get_double_element(json_array_get_array_element(nd, k), 0);
    nodes[k][1] = json_array_get_double_element(json_array_get_array_element(nd, k), 1);
  }
  JsonArray *la = json_object_get_array_member(o, "latitude");
  lat[0] = json_array_get_double_element(la, 0);
  lat[1] = json_array_get_double_element(la, 1);
  *clamped = json_object_get_boolean_member(o, "contrast_clamped");
  json_node_unref(n);
  return count;
}

/* y of the curve at x, by linear interpolation of the samples */
static double x10_at(const double *xs, const double *ys, const int n, const double x)
{
  for(int k = 1; k < n; k++)
    if(xs[k] >= x)
    {
      const double t = xs[k] > xs[k - 1] ? (x - xs[k - 1]) / (xs[k] - xs[k - 1]) : 0.0;
      return ys[k - 1] + t * (ys[k] - ys[k - 1]);
    }
  return ys[n - 1];
}

static int cmd_x10filmic(const char *raw, const char *xmp, const char *outdir)
{
  (void)outdir;
  MUST(dtb_open(raw, xmp));
  int end = 0;
  MUST(dtb_param_set("filmicrgb", 0, "contrast", "1.0"));
  MUST(dtb_history_seal());
  const int h0 = history_count(&end);
  char *s = NULL;
  MUST(dtb_module_action("filmicrgb", 0, "curve", "{}", &s));
  double x1[256], y1[256], nd[5][2], lat[2];
  int clamped = 0;
  const int n1 = x10_points(s, x1, y1, nd, lat, &clamped);
  int mono = 1, inside = 1;
  for(int k = 0; k < n1 && k < 256; k++)
  {
    if(y1[k] < -1e-6 || y1[k] > 1.0 + 1e-6) inside = 0;
    if(k && y1[k] < y1[k - 1] - 1e-5) mono = 0;
  }
  double worst = 0.0;
  for(int k = 1; k < 4; k++) worst = MAX(worst, fabs(x10_at(x1, y1, n1, nd[k][0]) - nd[k][1]));
  fprintf(stdout, "RESULT filmic curve: %d points, non-decreasing %d, inside 0..1 %d, grey node (%.3f, %.3f), latitude %.3f .. %.3f, "
          "inner nodes off the curve by %.4f, contrast clamped %d\n", n1, mono, inside, nd[2][0], nd[2][1], lat[0], lat[1], worst, clamped);
  CHECK(n1 == 256, "the curve has %d points, not 256", n1);
  CHECK(mono && inside, "the curve is not non-decreasing inside 0..1");
  CHECK(worst < 0.02, "a node is off the curve by %.4f", worst);
  CHECK(lat[0] >= nd[0][0] - 1e-6 && lat[1] <= nd[4][0] + 1e-6 && lat[0] < lat[1], "latitude %.3f .. %.3f outside the nodes", lat[0], lat[1]);
  CHECK(history_count(&end) == h0, "the curve action wrote history");
  // a higher contrast: steeper around the grey node
  MUST(dtb_param_set("filmicrgb", 0, "contrast", "1.6"));
  MUST(dtb_history_seal());
  MUST(dtb_module_action("filmicrgb", 0, "curve", "{}", &s));
  double x2[256], y2[256], nd2[5][2], lat2[2];
  const int n2 = x10_points(s, x2, y2, nd2, lat2, &clamped);
  const double g = nd[2][0];
  const double s1 = x10_at(x1, y1, n1, g + 0.05) - x10_at(x1, y1, n1, g - 0.05);
  const double s2 = x10_at(x2, y2, n2, g + 0.05) - x10_at(x2, y2, n2, g - 0.05);
  fprintf(stdout, "RESULT filmic contrast 1.0 -> 1.6: rise around grey %.4f -> %.4f\n", s1, s2);
  CHECK(s2 > s1, "a higher contrast did not make the curve steeper (%.4f -> %.4f)", s1, s2);
  MUST(dtb_close());
  return g_fail;
}
