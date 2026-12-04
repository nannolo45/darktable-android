# darktable-android

An unofficial Android port of [darktable](https://www.darktable.org): darktable's own processing engine, unmodified, under a touch interface for phone and tablet. Edits are stored as normal darktable XMP sidecars, so they open in desktop darktable and the other way round. Photos are read from the phone's folders; LightPhotoLibrary, a separate self-hosted library, is an optional add-on.

Status: Phase 0 (feasibility experiments). Nothing here is usable yet.

Builds (each merge publishes a pre-release `dt-android-<commit>` on GitHub; debug builds, not darktable releases):

- `darktable-arm64-v8a.apk`: **darktable only**, the version for people without LightPhotoLibrary (no network permission).
- `dt-android-arm64-v8a.apk`: darktable with the LightPhotoLibrary add-on (switched on and off in Settings › add-ons).

Both have the same application id, so either installs over the other and keeps the photos and edits.

- Plan: [`docs/PLAN.md`](docs/PLAN.md)
- Rules for coding agents: [`CLAUDE.md`](CLAUDE.md)
- Work package briefs: [`docs/briefs/`](docs/briefs)
- Experiment write-ups: `docs/experiments/`

Licence: GPL-3.0-or-later, like darktable. This project is not affiliated with or endorsed by the darktable project.
