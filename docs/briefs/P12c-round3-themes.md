# P12c: round-3 themes (film box, instant, grade) and a consistency pass

Owner, 20 Dec 2026, after three rounds of mockups (canvas "Analog themes, round 3"): build three of them, each taken
from one named object, calm and plain, the object only in small touches; add a neutral grey variant to each so that the
typeface and the touches are what tells them apart; give the existing themes the same consistency check.

## Delivered
- Skins `filmbox` (from the Kodak Tri-X 400 box), `instant` (Polaroid 600 film), `grade` (Ilford Multigrade filters),
  darktable's panels layout, dark / mid grey / light each (`app/ui-theme/<skin>[-mid|-light]-tokens.json`). Brand
  names are only in comments: the settings show "film box", "instant", "grade" (Italian: scatola, istantanea, gradazione).
- Mid grey of the three: the same greys, zero chroma (TokensTest.roundThreeSkins); only the accent is a dark ink.
- Touches, as tokens any skin can turn on (`tokens.json` comment): `shape.thumbFrame` none | instant | gel,
  `shape.tabIndicator` line | stripe, `shape.sliderFill` plain | ramp, `font.caption`, colours `thumbFrame`,
  `thumbFrameInk`, `stripe1..5`, `grade0..5`. Code: Lighttable.kt (InstantFrame, gel tag), Common.kt (activeTab
  stripe), Controls.kt (ramp fill). No touch is drawn on the photo being edited.
- Fonts: Libre Franklin, Nunito Sans, Figtree, Newsreader, Caveat (OFL, fonts/README.md).
- Consistency pass on all skins: type scale, spacing scale, button/row/top-bar heights were already equal in every
  skin (TokensTest.theScaleIsSmallInEverySkin). Found: the lighttable panel buttons' radius differed from the control
  radius in modern (6 vs 10), sumi (4 vs 2) and soft (6 vs 16); now equal, and the test checks it for every skin.
- Contrast: `python3 -I tools/app/ui-contrast.py --check` covers the nine new sets, none under 4.5:1.

## Reproduce
`python3 -I tools/app/ui-contrast.py --check`, `python3 -I tools/l10n/check-strings.py`, p2a-app (TokensTest,
P12aThemesScreenshotTest renders every theme and variant), apk-only.

## Softer accents (owner, same evening)
"For all the themes, move the accent colours towards more pastel / desaturated ones": every skin with a coloured
accent (modern, sumi, soft, film box, instant, grade; darktable's is grey, original darktable follows desktop) has its
accent, and the curve, band and node colours that used it, softened: dark variants lighter and at most 55 % HSL
saturation, mid and light at 60 % of their saturation, each then darkened or lightened just enough to keep 4.5:1 on
page, panel, header and raised (`ui-contrast.py --check`). The instant stripe is softened the same way.
