# Tone mapper sample photos

Brief P13b-3. **One photo is in the app**: c03 below (Fujifilm X-A10, raw.pixls.us, CC0), rendered with each pixel
workflow. The other ten candidates are **unused**; they stay listed as the record of what was looked at. No raw file
is in this repository, only the six renders.

## Bundled: c03

| file in the app (`app/darkroom/src/main/res/drawable-nodpi/`) | workflow (`PixelWorkflow` value) | bytes | SHA-256 |
|---|---|---|---|
| `tone_sample_sigmoid.jpg` | `scene-referred (sigmoid)` | 60893 | `5d8a1d3a657d0a5a0f466d424edec063872dbf0b30d2af8a278343e5cd4cae89` |
| `tone_sample_filmic.jpg` | `scene-referred (filmic)` | 54834 | `178f3ef0a443648963f343e470a0a5030698855e55db5060b40b2902d70762db` |
| `tone_sample_agx.jpg` | `scene-referred (AgX)` | 60838 | `676c9b4427bd71c0a13dc218adc2f582ab604470582e6ebb58a0c94678ae76fb` |
| `tone_sample_spektrafilm.jpg` | `scene-referred (spektrafilm)` | 66435 | `1dfe2cc1dac719dad238977efd8dd412bda3784fafae502a98416895357c2e15` |
| `tone_sample_display.jpg` | `display-referred (legacy)` | 59878 | `319845cc1f9642bc54abd00f7e04acaa07c30396c8fb74c76d83a8c53c98d888` |
| `tone_sample_none.jpg` | `none` (the "before") | 43596 | `ff923df9ea91c82e0f697def109d0b6770911aeee6ed159d83c15d9269ce91e4` |

- Source: https://raw.pixls.us/getfile.php/3570/nice/Fujifilm%20-%20X-A10%20-%2012bit%2012bit%20uncompressed%20(3:2).RAF,
  SHA-256 `05309c5434500cc53d5782072cc0dcdd947d2f0a34f0ddcd4656c82cc7803272` (24745392 bytes), camera Fujifilm X-A10
  (lens XC16-50mmF3.5-5.6 OIS II, 16 mm, f/13, 1/400 s, ISO 200, taken 2019-09-14, added to the site 2019-11-23).
  EXIF page https://raw.pixls.us/getfile.php/3570/exif/DSCF8207.RAF.exif.txt; the file's Artist/Copyright fields are empty.
- Licence as stated: "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/; read
  first on 2026-12-13T20:45:51Z and again, by the render run itself, on **2026-12-13T21:19:13Z** (same CC0 cell, same SHA-256).
- Rendered on 2026-12-13 (about 21:19Z) by run 49165126210 of `.github/workflows/tone-samples.yml` at commit
  `c7ad1dbfdb294dc54986c8254f5848edac869b8b`; release
  [`tone-samples-c7ad1dbfdb29`](https://github.com/nannolo45/darktable-android/releases/tag/tone-samples-c7ad1dbfdb29)
  (files `c01-<workflow>.jpg`, copied unchanged into the app; `render.log` lists the modules of each default edit).
  sRGB JPEG, 720 x 480, quality 85, no metadata. Linux x86_64 build of the pinned darktable, not a phone.
- The default edits (from `render.log`): every one has rawprepare, demosaic, colorin, colorout, gamma, temperature,
  highlights, flip; the scene-referred ones add channelmixerrgb and exposure and their tone mapper (sigmoid, filmicrgb,
  agx, spektrafilm; spektrafilm with its data pack fetched by `schema/extractor/fetch_spektrafilm_pack.py`);
  display-referred adds basecurve; "none" adds nothing.
- Exact `tools/tone-samples/request.json` of that commit:

```json
{
 "stage": "render",
 "thumbs_max": 180,
 "long_edge": 720,
 "quality": 85,
 "workflows": [
  "scene-referred (sigmoid)",
  "scene-referred (filmic)",
  "scene-referred (AgX)",
  "scene-referred (spektrafilm)",
  "display-referred (legacy)",
  "none"
 ],
 "picks": [
  {
   "url": "https://raw.pixls.us/getfile.php/3570/nice/Fujifilm%20-%20X-A10%20-%2012bit%2012bit%20uncompressed%20(3:2).RAF",
   "sha256": "05309c5434500cc53d5782072cc0dcdd947d2f0a34f0ddcd4656c82cc7803272",
   "shows": "green mountain slope and meadow, blue sky with clouds",
   "thumb": 18
  }
 ]
}
```

To make them again (for example after an engine update): push that request (any change under `tools/tone-samples/`
on branch `p13b-3-tone-samples` starts the workflow, or dispatch it), then copy `c01-<slug>.jpg` of the new release
to `tone_sample_<slug>.jpg`. `app/darkroom` maps each workflow to its picture in `ToneSamples.kt`.

## Source and licence

All files come from [raw.pixls.us](https://raw.pixls.us/). The licence was read per file from the site's own listing,
`https://raw.pixls.us/json/getrepository.php?set=all` (the JSON its table is filled from), on **2026-12-13T20:45:51Z**. An entry counts as CC0 only when its licence
cell is exactly the site's CC0 link, as sent:

    <a href='https://creativecommons.org/publicdomain/zero/1.0/' title='Creative Commons 0 - Public Domain' class='cc'>co</a>

("co" is two glyphs of the site's licence icon font.) Any other cell is left out (`tools/tone-samples/samples.py`,
`parse`). On that day the listing had 2020 entries: 1874 with this CC0 cell, 146 "Creative Commons - Attribution,
Non-Commercial, ShareAlike 4.0" (not used). The site's upload form has the uploader declare: "I declare that I own full
rights to this file and I hereby release it under the CC0 license into the public domain." The SHA-256 of every
download was compared with the one in the listing (all equal).

## Candidates (stage 1; only c03 is used)

Previews: release [`tone-samples-599f2ecd5214`](https://github.com/nannolo45/darktable-android/releases/tag/tone-samples-599f2ecd5214), sRGB JPEG, long edge
1000 px, quality 88, no metadata: `<name>-sigmoid.jpg` (workflow "scene-referred (sigmoid)", the default) and
`<name>-none.jpg` (workflow "none"). The release also holds `index.json`, `index.md` and `render.log` (the modules of
each default edit).

| name | shows | camera (listing: make, model, mode) | raw, direct URL | SHA-256 of the raw | licence as stated | EXIF page | remarks |
|---|---|---|---|---|---|---|---|
| c01 | red rocks, trees and clouds mirrored in a pond | Sony ILCE-7R, 14bit 14bit compressed (3:2) | https://raw.pixls.us/getfile.php/846/nice/Sony%20-%20ILCE-7R%20-%2014bit%2014bit%20compressed%20(3:2).ARW | `12240fdb6d03ef3fbfeae7898f374976ae2221418942fc28f0b2aa933ba058ba` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/846/exif/DSC06741.ARW.exif.txt |  |
| c02 | alpine valley with a stream | Olympus E-420, 16bit (4:3) | https://raw.pixls.us/getfile.php/2150/nice/Olympus%20-%20E-420%20-%2016bit%20(4:3).ORF | `4b981b6e82357514b00183f3c676202625a61684373cc32decb361639ed2eec4` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/2150/exif/P4232993.ORF.exif.txt |  |
| c03 | green mountain slope and meadow (**bundled**, see above) | Fujifilm X-A10, 12bit 12bit uncompressed (3:2) | https://raw.pixls.us/getfile.php/3570/nice/Fujifilm%20-%20X-A10%20-%2012bit%2012bit%20uncompressed%20(3:2).RAF | `05309c5434500cc53d5782072cc0dcdd947d2f0a34f0ddcd4656c82cc7803272` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/3570/exif/DSCF8207.RAF.exif.txt |  |
| c04 | road through dry land under cumulus clouds | Canon EOS Kiss X80, RAW (3:2) | https://raw.pixls.us/getfile.php/3099/nice/Canon%20-%20EOS%20Kiss%20X80%20-%20RAW%20(3:2).CR2 | `155878290528ff91f67b4f9ffed5d765e80ede5fb0c36fca40107c0b7f5c1d9d` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/3099/exif/IMG_3688.CR2.exif.txt | a road warning sign (no brand) |
| c05 | backlit sky over green hills | Fujifilm X30, 12bit 12bit uncompressed (4:3) | https://raw.pixls.us/getfile.php/1144/nice/Fujifilm%20-%20X30%20-%2012bit%2012bit%20uncompressed%20(4:3).RAF | `1f65f680600c85a6f561d2b0ad7cd1f9d93ee7f733aafe4ecd37667d984dd6c4` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/1144/exif/20160604_0009.RAF.exif.txt |  |
| c06 | snowy mountains mirrored in a lake | Canon EOS Rebel T4i, RAW (3:2) | https://raw.pixls.us/getfile.php/2203/nice/Canon%20-%20EOS%20Rebel%20T4i%20-%20RAW%20(3:2).CR2 | `65257f38bc68a11b9185ac710b3a442a19aa1c082afb01b668bf33e6836b6b2d` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/2203/exif/IMG_6980.CR2.exif.txt | the file's EXIF names a person as artist and copyright holder (see its EXIF page); the site lists it as CC0 all the same |
| c07 | mountains with clouds and shadowed forest | Canon EOS 750D, RAW (3:2) | https://raw.pixls.us/getfile.php/1982/nice/Canon%20-%20EOS%20750D%20-%20RAW%20(3:2).CR2 | `38cdb173fe1ea083f4d475285d3080db49d7f3c7cdcb49bf1968fceeed66c85c` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/1982/exif/IMG_5474.CR2.exif.txt |  |
| c08 | cathedral across a river, seen from under a dark bridge | Canon PowerShot G12, RAW (4:3) | https://raw.pixls.us/getfile.php/1767/nice/Canon%20-%20PowerShot%20G12%20-%20RAW%20(4:3).cr2 | `6f2750c7cb144eee80a91431e2ce8df66dd229c3e1f1453bf80409ca669a8614` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/1767/exif/2017_09_20_img_1146.cr2.exif.txt | a landmark building; a moored boat with a name board and, very small, people on the quay |
| c09 | trees against the light, paved ground | Panasonic DC-G100, 16:9 | https://raw.pixls.us/getfile.php/4414/nice/Panasonic%20-%20DC-G100%20-%2016:9.RW2 | `3e5c70b1bfb1d70b327a6e7d1f19c91f2551799844def840aa595dd7e8cb6edc` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/4414/exif/P1000348.RW2.exif.txt |  |
| c10 | coastal cliff, half in shade, over water | Canon EOS 700D, RAW (3:2) | https://raw.pixls.us/getfile.php/1474/nice/Canon%20-%20EOS%20700D%20-%20RAW%20(3:2).CR2 | `aaedb31e6df5372716afa5fe28ffda82826063a7c53a34f352c9424d1021b1f6` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/1474/exif/_MG_1948.CR2.exif.txt | a few people on the pier, a few pixels high, no faces to make out |
| c11 | trees in a field under clouds | Olympus E-510, 16bit (4:3) | https://raw.pixls.us/getfile.php/5449/nice/Olympus%20-%20E-510%20-%2016bit%20(4:3).ORF | `efab3d91a4f52ce65a428c15af5a54a170ef5961fb7765265c432faf19d6744c` | "Creative Commons 0 - Public Domain", https://creativecommons.org/publicdomain/zero/1.0/ | https://raw.pixls.us/getfile.php/5449/exif/Olympus_E510-4.ORF.exif.txt |  |

raw.pixls.us has no page per file; the listing (https://raw.pixls.us/) is the page, and the two links of an entry are
its download ("raw, direct URL") and its EXIF dump ("EXIF page").

Looked at and dropped (all CC0 entries): Sony NEX-3N (dull), Google Pixel 6 Pro (hazy), Panasonic DMC-FZ330 (dark lens
corners without lens correction), Samsung Galaxy S23 (a finger in the frame), Canon PowerShot G9 (lens flare; the
"none" render looks better than the default). Their renders are in release `tone-samples-618f96824608`.

## How these were made (and how to make them again)

Everything runs in the workflow `.github/workflows/tone-samples.yml` on a GitHub runner (the build workspace cannot
reach raw.pixls.us). It runs on a push to `p13b-3-tone-samples` that changes `tools/tone-samples/**`, and reads
`tools/tone-samples/request.json`:

1. `"stage": "thumbs"`: `python3 -I tools/tone-samples/samples.py thumbs <out> 180` reads the listing, keeps CC0
   entries, reads each one's EXIF page, takes per camera model the entry with the brightest scene (exposure value from
   time, aperture and ISO: daylight outdoors), downloads the 180 brightest and makes contact sheets of the JPEG the
   camera embedded. Result: release `tone-samples-773f8d4382c0` (157 previews on `sheet-01.jpg` to `sheet-06.jpg`,
   `thumbs.json`). Commit 773f8d4382c0.
2. `"stage": "render"` with `"picks"` (URL and SHA-256 of each): `samples.py fetch <out> request.json` checks again in
   a fresh listing that every pick is a CC0 entry and that the SHA-256 is the listing's and the request's (otherwise
   the run stops), then `render_all.py <darktable prefix> <out> request.json` renders each with every workflow of
   `"workflows"`. Result: the release above. Commit 599f2ecd5214 (the request in that commit names the 11 picks).

One render, by hand, on a Linux build made by `tools/build-engine-linux.sh <darktable source> <prefix>`:

    tools/tone-samples/render.sh <prefix> <raw> "<PixelWorkflow value>" <long edge px> <out.jpg> [<jpeg quality, 85>]

for example `tools/tone-samples/render.sh /home/runner/dt-linux c01.arw "scene-referred (AgX)" 720 c01-agx.jpg 85`.
It builds `tools/tone-samples/dtb_tone_render.c` (dtbridge.h only) and runs it on a copy of the raw in an empty folder:
`dtb_init`, `dtb_workflow_set(<workflow>)`, `dtb_open(<raw>, NULL)` (a new photo: no sidecar, an empty library),
`dtb_export` with `{"format":"jpeg","quality":q,"max_width":n,"max_height":n,"profile":"srgb","high_quality":true,
"metadata_flags":0}`. "scene-referred (spektrafilm)" needs spektrafilm's data pack: the workflow fetches it with
`schema/extractor/fetch_spektrafilm_pack.py` and sets `XDG_DATA_HOME` (not exercised in stage 1, where only sigmoid and
none were rendered; in stage 2 all six rendered, spektrafilm included).

Stage 2 set `"picks"` to c03 alone, `"long_edge": 720`, `"quality": 85` and the six `PixelWorkflow` values (see
"Bundled: c03" above); a pick is numbered by its position in `"picks"`, so c03 came out as `c01-*.jpg`.

Numbers above are from GitHub's x86_64 runners, not a phone.
