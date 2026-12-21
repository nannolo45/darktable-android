// SPDX-License-Identifier: GPL-3.0-or-later
/* darktable 5.8 parity, included by dtb_test.c */

/* C91: color mapping's panel (colormapping.c): acquire as source / target from the module's input, the clusters
 * desktop draws (3x3 sRGB grid per cluster), the remembered source (flowback) carried to a module without one,
 * "number of clusters" clearing source and target (gui_changed); refusals change nothing */
static int cm_side(JsonObject *o, const char *side, int n, double *wsum)
{
  if(json_object_get_null_member(o, side)) return 0;
  JsonObject *s = json_object_get_object_member(o, side);
  JsonArray *grid = json_object_get_array_member(s, "grid");
  JsonArray *w = json_object_get_array_member(s, "weight");
  int ok = (int)json_array_get_length(grid) == n && (int)json_array_get_length(w) == n;
  *wsum = 0.0;
  for(int k = 0; ok && k < n; k++)
  {
    *wsum += json_array_get_double_element(w, k);
    JsonArray *g = json_array_get_array_element(grid, k);
    ok = json_array_get_length(g) == 9;
    for(int c = 0; ok && c < 9; c++)
    {
      const char *hex = json_array_get_string_element(g, c);
      ok = hex && strlen(hex) == 7 && hex[0] == '#';
    }
  }
  return ok ? 1 : -1;
}

static int cmd_cmclusters(const char *raw, const char *xmp, const char *outdir)
{
  (void)outdir;
  MUST(dtb_open(raw, xmp));
  int end = 0;
  const int h0 = history_count(&end);
  char *s = NULL;

  // refusals
  EXPECT(dtb_module_action("colormapping", 0, "acquire", "{\"which\":\"both\"}", &s), DTB_E_ARG);
  dtb_free(s); s = NULL;
  EXPECT(dtb_module_action("colormapping", 0, "set_clusters", "{\"n\":9}", &s), DTB_E_RANGE);
  dtb_free(s); s = NULL;
  CHECK(history_count(&end) == h0, "a refusal wrote history");

  // acquire as source
  MUST(dtb_module_action("colormapping", 0, "acquire", "{\"which\":\"source\"}", &s));
  JsonNode *n1 = jparse_owned(s); s = NULL;
  JsonObject *o1 = json_node_get_object(n1);
  double ws = 0.0, wt = 0.0;
  const int src = cm_side(o1, "source", 3, &ws);
  fprintf(stdout, "RESULT acquire source: flag %d, n %d, source grid ok %d, weights sum %.3f, history %d -> %d\n",
          (int)json_object_get_int_member(o1, "flag"), (int)json_object_get_int_member(o1, "n"), src, ws, h0,
          history_count(&end));
  CHECK(json_object_get_int_member(o1, "flag") == 1, "flag after source is not HAS_SOURCE");
  CHECK(src == 1, "source clusters missing or malformed");
  CHECK(fabs(ws - 1.0) < 0.01, "source weights sum to %.3f", ws);
  CHECK(history_count(&end) > h0, "acquire wrote no history");
  json_node_unref(n1);

  // clusters reads back the same, writes nothing
  const int h1 = history_count(&end);
  MUST(dtb_module_action("colormapping", 0, "clusters", "{}", &s));
  JsonNode *n2 = jparse_owned(s); s = NULL;
  CHECK(!json_object_get_boolean_member(json_node_get_object(n2), "source_remembered"), "own source shown as remembered");
  CHECK(history_count(&end) == h1, "clusters wrote history");
  json_node_unref(n2);

  // acquire as target: both sides, the module maps
  MUST(dtb_module_action("colormapping", 0, "acquire", "{\"which\":\"target\"}", &s));
  JsonNode *n3 = jparse_owned(s); s = NULL;
  JsonObject *o3 = json_node_get_object(n3);
  const int tgt = cm_side(o3, "target", 3, &wt);
  fprintf(stdout, "RESULT acquire target: flag %d, target grid ok %d, weights sum %.3f\n",
          (int)json_object_get_int_member(o3, "flag"), tgt, wt);
  CHECK(json_object_get_int_member(o3, "flag") == 3, "flag after target is not HAS_SOURCE_TARGET");
  CHECK(tgt == 1, "target clusters missing or malformed");
  json_node_unref(n3);
  uint8_t *px = NULL;
  int w = 0, h = 0;
  MUST(dtb_render_preview(384, &px, &w, &h));
  dtb_free(px);

  // number of clusters: clears both; the remembered source is shown
  MUST(dtb_module_action("colormapping", 0, "set_clusters", "{\"n\":4}", &s));
  JsonNode *n4 = jparse_owned(s); s = NULL;
  JsonObject *o4 = json_node_get_object(n4);
  fprintf(stdout, "RESULT set_clusters 4: flag %d, target %s, source remembered %d\n",
          (int)json_object_get_int_member(o4, "flag"), json_object_get_null_member(o4, "target") ? "cleared" : "kept",
          json_object_get_boolean_member(o4, "source_remembered"));
  CHECK(json_object_get_null_member(o4, "target"), "target kept after a new number of clusters");
  CHECK(json_object_get_boolean_member(o4, "source_remembered"), "the acquired source is not remembered");
  CHECK(json_object_get_int_member(o4, "n") == 3, "remembered source shows n %d, not 3", (int)json_object_get_int_member(o4, "n"));
  json_node_unref(n4);

  // acquire as target again: the remembered source comes with it (and its 3 clusters)
  MUST(dtb_module_action("colormapping", 0, "acquire", "{\"which\":\"target\"}", &s));
  JsonNode *n5 = jparse_owned(s); s = NULL;
  JsonObject *o5 = json_node_get_object(n5);
  fprintf(stdout, "RESULT target with remembered source: flag %d, n %d\n", (int)json_object_get_int_member(o5, "flag"),
          (int)json_object_get_int_member(o5, "n"));
  CHECK(json_object_get_int_member(o5, "flag") == 3 && json_object_get_int_member(o5, "n") == 3,
        "the remembered source was not taken with the target");
  json_node_unref(n5);
  MUST(dtb_close());
  return g_fail;
}
