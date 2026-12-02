# Firmware leads

Font decoding is now successful. See [firmware-fonts/README.md](firmware-fonts/README.md); its comparison gallery, `research/firmware-fonts/index.html`, is gitignored and is regenerated locally by `scripts/extract-firmware-fonts.py`. The notes below describe earlier investigation stages and are superseded on font-format recovery: the main 16×16 and 12×16 JIS banks and several embedded monochrome banks now have SVG and TTF exports. Their use by the climate UI remains unconfirmed.

Read-only inspection on 2026-10-07. The launcher draws its airflow and fan symbols from sourced ISO 7000 vectors (`scripts/import-iso-icons.py`, provenance in `assets/vendor/iso7000/manifest.json`) and draws labels and numerals with Noto Sans JP and Crown Mono (`assets/fonts`). It does not use the OEM climate assets or OEM fonts.

Source CD extraction: `/Users/malonso/Downloads/86271_V253B0`.

- `117/FONT.BIN` and `118/FONT.BIN`: 659,456 bytes each; header begins `.FNT`, `V117100A`, `May 21 1999`, `AISIN AW co.LTD`.
- `129/FONT.BIN`, `141/FONT.BIN`, `146/FONT.BIN`: 507,904 bytes each; header `V117100B`, `Dec 7 1999`.
- `152/FONT.BIN`: 530,432 bytes; header `V152100B`, `June 9 2000`.
- These are binary font containers, not recognized TTF/OTF files. No glyph mapping or rendering format was established in this pass.

Earlier extraction directory: `/Users/malonso/Downloads/crown-screen-assets`.

Its `denso-resources/index.json` records these named font candidates in `LOADING.KWI`:

| Resource | Offset | Size | Extracted file |
| --- | --- | --- | --- |
| `dext_font_datmod_1612` | `0xf381d70` | 30,080 | `denso-resources/dext_font_datmod_1612_003ced6c.bin` |
| `dext_font_datmod_1616` | `0xf389370` | 30,080 | `denso-resources/dext_font_datmod_1616_003d636c.bin` |

Offsets/sizes above are from the existing extraction index, not independently revalidated. The prior scripts include climate shape matching and raw fan searches; this pass did not redo that extraction work. No confirmed climate asset was found during this bounded inspection.

Superseded prototype stages: the first prototype traced perspective-corrected contours from the supplied dashboard photographs, and a later revision replaced them with hand-fitted vector geometry and font-outlined labels. Both pipelines and their outputs have been removed from the repository and remain in git history. The two 30,080-byte font resources divide into 940 32-byte records; their initial 16×16 bit patterns resemble circled numerals, but no mapping to the climate labels was established and no complete glyph map was recovered.
