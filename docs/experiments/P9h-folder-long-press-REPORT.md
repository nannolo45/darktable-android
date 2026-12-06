# P9h · folder long press: report

1. Delivered: both items of the brief (done). Not done: renaming a LightPhotoLibrary folder from the app (it is a NAS folder or a place; outside the LPL contract).
2. Reproduce: `cd app && gradle :library:test --tests '*P9h*'`; the whole app: workflow `p2a-app`.
3. Results: see the p2a-app run of this branch (the build workspace cannot reach Google's Maven repository, so nothing was compiled there).
4. Upstream: nothing touched.
5. Decisions: desktop's collections module offers "remove…" on a film roll and "update path to files…"; the phone renames the folder itself instead, since there is no file manager step in between. Rename differs from desktop on purpose.
