# AISIN firmware font extraction

Decoded directly from all six user-supplied `FONT.BIN` files. See `manifest.json` for source paths, SHA-256 hashes, source version for each distinct bank, and undecoded sections. Versions 117/118 are identical; 129/141/146 are identical; 152 has another embedded-font revision. The two main bitmap banks are identical across all six files.

## Usable outputs

- `index.html`: comparison gallery with editable, live TTF samples and pixel previews.
- `jis-16x16/font.ttf`: 6,879 JIS characters, plus ASCII/normalization aliases.
- `jis-12x16/font.ttf`: the same character set in a narrower 12×16 cell.
- `v117-slot03-8x16/font.ttf`: narrow Latin and kana, among 539 source glyphs. This is the strongest condensed-text candidate found in these files, but its use on the climate screen is unconfirmed.
- `v117-slot02-8x8/font.ttf`: smaller Latin/kana font.
- Other mapped banks also have TTF exports; banks of navigation symbols and graphic fragments have SVG exports without fabricated Unicode assignments.
- Every bank has `glyphs.svg`, an SVG symbol sprite addressed by glyph IDs from `mapping.json`, and a complete `atlas.png` in the same glyph order as the map. `samples/u0041.svg` and `samples/u0043.svg` are standalone ASCII A/C exports where available.

These fonts preserve monochrome pixels as rectangular vector contours. They scale without image blur, but the original stair steps remain. They are **not recovered smooth OEM outlines**. The TTF advance is one bitmap cell; baseline is two pixels above the cell bottom. Those metrics are explicit conversion choices. No kerning table or original font name was recovered. ASCII aliases use the corresponding fullwidth JIS glyphs without changing their shape.

## Observed format

The main file begins with a `.FNT`/AISIN header followed by apparent SH-family executable code. Font data is not a TTF or OTF payload.

- At `0x1000`, 7,808 slots of 32 bytes each, 16×16, one bit per pixel, MSB first. Slot index is `(JIS row - 0x21) * 94 + (JIS column - 0x21)`. Valid JIS X 0208 positions decode through Python's `euc_jp` codec. Last slot is row 0x74, column 0x26.
- At `0x40000`, the same slots in 24 bytes each: 12×16 bits, packed continuously, without padding each row to a byte boundary.
- At `0x70000`, an embedded `.FNT` container. Big-endian length at +8. A 23-slot descriptor table starts at +0x1a: kind, flags, height, width, first ID, last ID. Corresponding 8-byte directory entries start at +0xdc: relative offset (u32), count (u16), record size (u16). `0xffffffff` marks absent banks.
- Each decoded `0x11` bank starts with a big-endian glyph count, then fixed records: 16-bit glyph ID followed by packed MSB-first rows. Some rows have padding; row stride is derived from record size and height. The 6×10 digit bank uses a 16-bit row stride.
- Kind 1 character IDs decode as CP932 where valid. Kind 5 digit IDs also decode as CP932. Other symbol IDs remain unassigned. Invalid character codes are retained in SVG and the map.
- Flag `0x13` banks remain undecoded. One has variable-length storage despite its directory record-size field. Their raw ranges are saved separately; no guessed color or compression interpretation is exported as a font.

The extractor checks signatures, counts, fixed record bounds, and row stride. The verification script reopens generated TTF files and compares every mapped glyph's bounds and advance against its decoded bitmap. The generated Japanese, Latin, digit and navigation-symbol previews were visually inspected.

## Reproduce

```sh
/opt/homebrew/bin/python3 scripts/extract-firmware-fonts.py
/opt/homebrew/bin/python3 scripts/verify-firmware-fonts.py
```

FontForge's Python module is installed locally and used only to build and verify TrueType output. `--no-ttf` exports SVG/PNG/JSON using Python's standard library alone. Original firmware files are read only. No font substitution has been applied to the climate prototype yet.
