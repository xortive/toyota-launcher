# ISO 7000 vector sources

Original SVG vectorizations by Wikimedia contributor **Mrmw**, released under **CC0 1.0** on their file-description pages. These are third-party vectorizations of ISO registered symbols, not official ISO-issued vector files. The original downloaded files are preserved here without modifications; `manifest.json` records hashes, source pages and conversion details.

| Production asset | ISO 7000 source |
|---|---|
| Face, header climate tile | 1865 |
| Face and feet | 1867 |
| Feet | 1866 |
| Feet and windshield | 1860B |
| Fan separator | 0089 |

1860A is retained for comparison; 1860B is used because its thinner windshield outline and smaller defrost arrows are closer to the supplied photograph. The 1867 file's description mistakenly says 1866, but the SVG contains both outlet arrows.

Production conversion removes the gray corner registration marks and the white zero-area helper path, expands strokes to filled contours, and normalizes SVG commands through FontForge. The 200×200 source canvas and all symbol proportions remain intact. FontForge's coordinate quantization is approximately 1/1024 source unit. No horizontal or vertical fitting or independent component resizing is applied. Reference adaptations fill the original fan blade outlines and add a 4-unit stroke around airflow arrows. Components are exported as separate paths so defrost waves stay solid through windshield intersections. These edits apply to production copies; downloaded originals remain unchanged.

Run `python3 scripts/fetch-iso-icons.py` to download with curl, then `/opt/homebrew/bin/python3 scripts/import-iso-icons.py`, `python3 scripts/build-vector-assets.py` and `python3 scripts/sync-android-assets.py`. FontForge's Python module is needed for importing, not at runtime.

Source pages: [1865](https://commons.wikimedia.org/wiki/File:ISO_7000_-_Ref-No_1865.svg), [1866](https://commons.wikimedia.org/wiki/File:ISO_7000_-_Ref-No_1866.svg), [1867](https://commons.wikimedia.org/wiki/File:ISO_7000_-_Ref-No_1867.svg), [1860B](https://commons.wikimedia.org/wiki/File:ISO_7000_-_Ref-No_1860B.svg), [0089](https://commons.wikimedia.org/wiki/File:ISO_7000_-_Ref-No_0089.svg). [CC0 dedication](https://creativecommons.org/publicdomain/zero/1.0/).
