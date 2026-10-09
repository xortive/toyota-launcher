#!/usr/bin/env python3
"""Decode the observed AISIN FONT.BIN banks without smoothing their pixels.

Run with Homebrew Python (fontforge is optional):
  /opt/homebrew/bin/python3 scripts/extract-firmware-fonts.py
"""
import argparse
import hashlib
import html
import json
import struct
import unicodedata
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SAMPLE = 'A/C DUAL LO M HI 0123456789 エアコン 外気温 ℃'


def pixels(data, width, height, stride_bits=None):
    stride_bits = stride_bits or width
    assert len(data)*8 >= stride_bits*height
    return [[bool(data[(y*stride_bits+x)//8] & (128 >> ((y*stride_bits+x)%8)))
             for x in range(width)] for y in range(height)]


def rectangles(rows):
    """Merge vertically adjacent equal horizontal runs; retain exact bit coverage."""
    result, active = [], {}
    for y, row in enumerate(rows + [[False]*len(rows[0])]):
        runs, x = set(), 0
        while x < len(row):
            if not row[x]:
                x += 1
                continue
            start = x
            while x < len(row) and row[x]:
                x += 1
            runs.add((start, x-start))
        for key in list(active):
            if key not in runs:
                start = active.pop(key)
                result.append((key[0], start, key[1], y-start))
        for key in runs:
            active.setdefault(key, y)
    return result


def path_for(rows):
    return ''.join(f'M{x} {y}h{w}v{h}h{-w}z' for x,y,w,h in rectangles(rows))


def decode_code(code):
    try:
        char = code.to_bytes(2, 'big').decode('cp932')
        return char if len(char) == 1 else None
    except UnicodeDecodeError:
        return None


def aliases(glyphs):
    cmap = {g['char']: g for g in glyphs if g.get('char')}
    # Firmware stores fullwidth JIS Latin forms. ASCII aliases use those same pixels.
    for char, glyph in list(cmap.items()):
        normalized = unicodedata.normalize('NFKC', char)
        if len(normalized) == 1:
            cmap.setdefault(normalized, glyph)
    return cmap


def write_png(path, rows):
    h, w = len(rows), len(rows[0])
    raw = b''.join(b'\0'+bytes(row) for row in rows)
    def chunk(kind, payload):
        return struct.pack('>I',len(payload))+kind+payload+struct.pack('>I',zlib.crc32(kind+payload)&0xffffffff)
    path.write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',w,h,8,0,0,0,0))+
                     chunk(b'IDAT',zlib.compress(raw))+chunk(b'IEND',b''))


def export_bank(out, bank, make_ttf):
    folder = out / bank['name']
    folder.mkdir(parents=True, exist_ok=True)
    glyphs = bank['glyphs']
    cmap = aliases(glyphs)
    symbols = []
    for g in glyphs:
        symbols.append(f'<symbol id="{g["id"]}" viewBox="0 0 {bank["width"]} {bank["height"]}"><path d="{path_for(g["pixels"])}"/></symbol>')
    (folder/'glyphs.svg').write_text('<svg xmlns="http://www.w3.org/2000/svg"><defs>'+''.join(symbols)+'</defs></svg>')
    samples = folder/'samples'
    samples.mkdir(exist_ok=True)
    for char in set(SAMPLE):
        if char in cmap:
            (samples/f'u{ord(char):04x}.svg').write_text(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {bank["width"]} {bank["height"]}"><path fill="currentColor" d="{path_for(cmap[char]["pixels"])}"/></svg>')
    # Raster preview: letters at 4x, no interpolation, followed by a code-order atlas.
    scale, cell = 4, max(bank['width'],bank['height'])+4
    sample_lines = ['A/C DUAL LO M HI', '0123456789', 'エアコン 外気温 ℃']
    width = max(800, max(len(t)*bank['width']*scale+32 for t in sample_lines))
    preview = [[240]*width for _ in range((len(sample_lines)*cell+8)*scale)]
    for line, text in enumerate(sample_lines):
        for column, char in enumerate(text):
            if char not in cmap:
                continue
            for y,row in enumerate(cmap[char]['pixels']):
                for x,on in enumerate(row):
                    if on:
                        for dy in range(scale):
                            preview[(line*cell+y+4)*scale+dy][(column*bank['width']+x+4)*scale:(column*bank['width']+x+5)*scale] = [25]*scale
    write_png(folder/'preview.png', preview)
    cols, zoom = 24, 2
    atlas = [[245]*(cols*cell*zoom) for _ in range(((len(glyphs)+cols-1)//cols)*cell*zoom)]
    for i,g in enumerate(glyphs):
        for y,row in enumerate(g['pixels']):
            for x,on in enumerate(row):
                if on:
                    for dy in range(zoom):
                        yy=((i//cols)*cell+y+2)*zoom+dy
                        xx=((i%cols)*cell+x+2)*zoom
                        atlas[yy][xx:xx+zoom]=[25]*zoom
    write_png(folder/'atlas.png', atlas)
    public = {k:v for k,v in bank.items() if k!='glyphs'}
    public['glyphs'] = [{k:v for k,v in g.items() if k!='pixels'} | {'rows':[''.join('1' if p else '0' for p in row) for row in g['pixels']]} for g in glyphs]
    public['aliases'] = {f'U+{ord(c):04X}':g['id'] for c,g in cmap.items()}
    (folder/'mapping.json').write_text(json.dumps(public,ensure_ascii=False,separators=(',',':')))
    if make_ttf and cmap:
        import fontforge
        font = fontforge.font()
        font.encoding = 'UnicodeFull'
        font.fontname = 'AisinExtracted-'+bank['name']
        font.familyname = 'AISIN Extracted '+bank['name']
        font.fullname = font.familyname
        font.em = bank['height']*64
        font.ascent = (bank['height']-2)*64
        font.descent = 128
        font.copyright = 'Extracted from user-supplied AISIN AW firmware. Original rights remain with their owners. No original outline or spacing metadata claimed.'
        for char,g in cmap.items():
            glyph = font.createChar(ord(char), f'uni{ord(char):04X}')
            pen = glyph.glyphPen()
            for x,y,w,h in rectangles(g['pixels']):
                left,right = x*64,(x+w)*64
                top,bottom = (bank['height']-2-y)*64,(bank['height']-2-y-h)*64
                pen.moveTo((left,bottom));pen.lineTo((left,top));pen.lineTo((right,top));pen.lineTo((right,bottom));pen.closePath()
            del pen
            glyph.width = bank['width']*64
        font.generate(str(folder/'font.ttf'))
        font.close()
        public['ttf'] = 'font.ttf'
    print(bank['name'],len(glyphs),'glyphs',len(cmap),'Unicode/ASCII mappings',flush=True)
    return {k:v for k,v in public.items() if k not in ('glyphs','aliases')}


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--source',type=Path,default=Path('/Users/malonso/Downloads/86271_V253B0'))
    parser.add_argument('--output',type=Path,default=ROOT/'research/firmware-fonts')
    parser.add_argument('--no-ttf',action='store_true')
    args=parser.parse_args()
    args.output.mkdir(parents=True,exist_ok=True)
    source_info=[];banks=[];seen=set()
    for version in ['117','118','129','141','146','152']:
        source=args.source/version/'FONT.BIN'
        data=source.read_bytes()
        source_info.append({'version':version,'file':str(source),'size':len(data),'sha256':hashlib.sha256(data).hexdigest()})
        for name,start,w,h,size in [('jis-16x16',0x1000,16,16,32),('jis-12x16',0x40000,12,16,24)]:
            key=(name,hashlib.sha256(data[start:start+7808*size]).hexdigest())
            if key in seen:
                continue
            seen.add(key);glyphs=[]
            for index in range(7808):
                row,col=divmod(index,94)
                try:
                    char=bytes([row+0xa1,col+0xa1]).decode('euc_jp')
                except UnicodeDecodeError:
                    continue
                off=start+index*size
                glyphs.append({'id':f'u{ord(char):04x}','char':char,'jis':f'{row+0x21:02x}{col+0x21:02x}',
                               'offset':off,'pixels':pixels(data[off:off+size],w,h)})
            banks.append({'name':name,'source_version':version,'width':w,'height':h,'format':'1bpp continuous MSB-first; 94-column JIS order','glyphs':glyphs})
        base=0x70000
        assert data[base:base+4]==b'.FNT'
        declared=struct.unpack_from('>I',data,base+8)[0]
        for slot in range(23):
            kind,flag,height,width,first,last=struct.unpack_from('>BBBBHH',data,base+0x1a+slot*8)
            off,count,size=struct.unpack_from('>IHH',data,base+0xdc+slot*8)
            if off==0xffffffff or not count:
                continue
            assert int.from_bytes(data[base+off:base+off+2],'big')==count
            following = [struct.unpack_from('>I',data,base+0xdc+j*8)[0] for j in range(23)]
            end = min([p for p in following if off < p < 0xffffffff] + [declared])
            body=data[base+off:base+end]
            key=(slot,hashlib.sha256(body).hexdigest())
            if key in seen:
                continue
            seen.add(key)
            if flag!=0x11:
                # Multi-plane icon records: retain bytes, do not guess color/coverage layout.
                (args.output/f'v{version}-slot{slot:02d}-raw.bin').write_bytes(body)
                source_info[-1].setdefault('undecoded_banks',[]).append({'slot':slot,'offset':base+off,'count':count,'record_size':size,'height':height,'width':width,'kind':kind,'flag':flag})
                continue
            assert off+2+count*size == end
            stride_bits=(size-2)*8//height
            assert stride_bits>=width and (size-2)*8%height==0
            glyphs=[]
            for i in range(count):
                pos=base+off+2+i*size
                code=int.from_bytes(data[pos:pos+2],'big')
                # kind 1: Shift-JIS character IDs; other kinds are symbol IDs.
                char=decode_code(code) if kind in (1,5) else None
                glyphs.append({'id':f'code{code:04x}','char':char,'code':f'{code:04x}','offset':pos,
                               'pixels':pixels(data[pos+2:pos+size],width,height,stride_bits)})
            banks.append({'name':f'v{version}-slot{slot:02d}-{width}x{height}','source_version':version,
                          'width':width,'height':height,'slot':slot,'kind':kind,'flag':flag,'stride_bits':stride_bits,
                          'format':'explicit big-endian code + MSB-first row bitmap','glyphs':glyphs})
    result=[export_bank(args.output,b,not args.no_ttf) for b in banks]
    (args.output/'manifest.json').write_text(json.dumps({'sources':source_info,'banks':result},indent=2))
    sections=[]
    styles=[]
    for b in result:
        name=b['name']
        links=f'<a href="{name}/glyphs.svg">SVG sprite</a> · <a href="{name}/mapping.json">Glyph map</a> · <a href="{name}/atlas.png">Complete atlas</a>'
        live=''
        if 'ttf' in b:
            links+=f' · <a href="{name}/font.ttf">TTF</a>'
            styles.append(f'@font-face{{font-family:"{name}";src:url("{name}/font.ttf") format("truetype")}}')
            if name in ('jis-16x16','jis-12x16','v117-slot02-8x8','v117-slot03-8x16'):
                live=f'<p>Live TTF sample — click to edit:</p><div class="live" contenteditable="true" spellcheck="false" style="font-family:\'{name}\'">A/C DUAL LO M HI 0123456789</div>'
        sections.append(f'<section><h2>{html.escape(name)}</h2><p>{links}</p>{live}<p>Source pixels at 4×:</p><img src="{name}/preview.png" alt="Firmware glyph samples"><details><summary>Full glyph atlas</summary><img src="{name}/atlas.png"></details></section>')
    (args.output/'index.html').write_text('<!doctype html><meta charset="utf-8"><title>AISIN firmware fonts</title><style>body{font:16px system-ui;background:#eee;color:#222;margin:32px}section{margin:36px 0}img{max-width:100%;image-rendering:pixelated}a{color:#165998}.live{font-size:64px;overflow:auto;white-space:nowrap;background:#205465;color:#f4eee3;padding:20px}'+''.join(styles)+'</style><h1>Extracted AISIN firmware fonts</h1><p>Exact bitmap pixels exported as SVG and rectangular TrueType outlines. Advances and baseline are conversion choices, not recovered OEM metrics. These are navigation fonts; climate usage is unconfirmed. Sample lines: A/C DUAL LO M HI; digits; エアコン 外気温 ℃. Blank positions indicate missing glyphs.</p>'+''.join(sections))


if __name__=='__main__':
    main()
