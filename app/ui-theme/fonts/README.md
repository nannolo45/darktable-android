# Packed fonts (brief P12a)

The Sumi and Soft skins name their typefaces in the tokens `font.body` and `font.display`. The fonts are in
`../src/main/res/font/`, each a Latin subset (Basic Latin, Latin-1, Latin Extended-A and a few punctuation marks and
symbols: enough for English and Italian) made by the Google Fonts API from the upstream fonts:

| Token value | Font | Weights | Upstream | Licence |
|---|---|---|---|---|
| `shipporiMincho` | Shippori Mincho | 400, 500 | https://github.com/fontdasu/ShipporiMincho | SIL OFL 1.1, `OFL-shippori-mincho.txt` |
| `zenKakuGothic` | Zen Kaku Gothic New | 400, 500 | https://github.com/googlefonts/zen-kakugothic | SIL OFL 1.1, `OFL-zen-kaku-gothic-new.txt` |
| `plusJakarta` | Plus Jakarta Sans | 400, 600, 800 | https://github.com/tokotype/PlusJakartaSans | SIL OFL 1.1, `OFL-plus-jakarta-sans.txt` |

Plus Jakarta Sans is packed whole (its Latin font). The OFL lets the fonts be bundled with software of any licence as
long as the licence text travels with them; the subsets keep the fonts' names, as the OFL's Reserved Font Name clause
allows for these families (none declares a Reserved Font Name).

To add a typeface: put its files in `res/font/`, add a case to `dtFontFamily` in `Theme.kt` and its key to
`DtShapes.FONTS` in `Tokens.kt`.
