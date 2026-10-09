#!/usr/bin/env python3
"""Check exported TTF bounds against decoded bitmaps, after reopening the fonts."""
import json
from pathlib import Path
import fontforge

root=Path(__file__).resolve().parents[1]/'research/firmware-fonts'
manifest=json.loads((root/'manifest.json').read_text())
total=0
for bank in manifest['banks']:
    folder=root/bank['name']
    mapping=json.loads((folder/'mapping.json').read_text())
    glyphs={g['id']:g for g in mapping['glyphs']}
    if 'ttf' not in bank:
        continue
    font=fontforge.open(str(folder/'font.ttf'))
    assert font.em==bank['height']*64
    checks=0
    for code,gid in mapping['aliases'].items():
        char=int(code[2:],16)
        points=[(x,y) for y,row in enumerate(glyphs[gid]['rows']) for x,p in enumerate(row) if p=='1']
        expected=(min(x for x,y in points)*64,
                  (bank['height']-3-max(y for x,y in points))*64,
                  (max(x for x,y in points)+1)*64,
                  (bank['height']-2-min(y for x,y in points))*64) if points else (0,0,0,0)
        assert font[char].boundingBox()==expected,(bank['name'],code,font[char].boundingBox(),expected)
        assert font[char].width==bank['width']*64
        checks+=1
    print(bank['name'],'PASS',checks,'mapped glyph bounds and advances')
    total+=checks
    font.close()
print('Verified',total,'TTF glyph mappings after reopening exported files')
