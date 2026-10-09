#!/usr/bin/env python3
"""Convert sourced ISO vectors to path-only SVGs, preserving the 200x200 canvas.

FontForge parses arcs/circles and expands source strokes. Reference adaptations
fill the fan and add 4 source units to the airflow arrows' stroke thickness.
Components remain separate paths so overlapping windshield/wave contours cannot
cancel one another's fill. The square canvas is never stretched.
"""
import hashlib
import json
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
import fontforge

ROOT=Path(__file__).resolve().parents[1]
SOURCE=ROOT/'assets/vendor/iso7000'
MAPPING={'face':'1865','face-feet':'1867','feet':'1866','feet-defrost':'1860B','fan':'0089','climate':'1865'}

class SvgPen:
    def __init__(self): self.parts=[]
    def point(self,p): return f'{p[0]:.6f} {200-p[1]:.6f}'
    def moveTo(self,p): self.parts.append('M'+self.point(p))
    def lineTo(self,p): self.parts.append('L'+self.point(p))
    def curveTo(self,*points): self.parts.append('C'+' '.join(self.point(p) for p in points))
    def closePath(self): self.parts.append('Z')
    def endPath(self): pass

def strip_registration(parent):
    for child in list(parent):
        if child.attrib.get('stroke')=='#999' or child.attrib.get('fill')=='#fff':
            parent.remove(child)
        else:
            strip_registration(child)

def components(parent, inherited=None):
    """Flatten SVG groups while retaining each component's own fill/stroke."""
    inherited = inherited or {}
    style = inherited | {k:v for k,v in parent.attrib.items()
                         if k in ('fill','stroke','stroke-width','stroke-linejoin','stroke-linecap')}
    if parent.tag.split('}')[-1] in ('path','circle'):
        shape=ET.Element(parent.tag, style | parent.attrib)
        yield shape
    else:
        for child in parent:
            yield from components(child,style)

records=[]
for name,number in MAPPING.items():
    source=SOURCE/f'{number}.svg'
    svg=ET.parse(source).getroot()
    assert svg.attrib['width']==svg.attrib['height']=='200'
    strip_registration(svg)
    shapes=list(components(svg))
    if name=='fan':
        # Four source blade outlines, closed against the hub, plus the hub.
        shapes=[shapes[i] for i in (0,2,4,6,8)]
        for shape in shapes:
            shape.set('fill','#000')
            shape.set('stroke','none')
    adapted=[]
    for shape in shapes:
        if shape.attrib.get('d','').startswith(('m100.15 ','m50.472 ','m42.249 ')):
            # Use the expanded outer contour as one solid silhouette, rather
            # than painting an outline around the original arrow.
            shape.set('fill','none')
            shape.set('stroke','#000')
            shape.set('stroke-width','4')
            shape.set('stroke-linejoin','miter')
            shape.set('data-solid-arrow','true')
        adapted.append(shape)
    shapes=adapted
    paths=[];all_bounds=[]
    with tempfile.NamedTemporaryFile(suffix='.svg') as cleaned:
        font=fontforge.font();font.em=200;font.ascent=200;font.descent=0
        glyph=font.createChar(65)
        for shape in shapes:
            component=ET.Element(svg.tag,svg.attrib)
            component.append(shape)
            ET.ElementTree(component).write(cleaned.name)
            glyph.clear()
            glyph.importOutlines(cleaned.name)
            if shape.attrib.get('data-solid-arrow')=='true':
                def area(contour):
                    x0,y0,x1,y1=contour.boundingBox()
                    return (x1-x0)*(y1-y0)
                outer=max(glyph.foreground,key=area)
                solid=fontforge.layer()
                solid+=outer
                glyph.foreground=solid
            # Union a component's expanded stroke and fill without combining
            # the independent windshield and heat-wave components.
            glyph.removeOverlap()
            pen=SvgPen();glyph.draw(pen)
            paths.append('<path fill-rule="nonzero" d="'+''.join(pen.parts)+'"/>')
            all_bounds.append(glyph.boundingBox())
        output='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 200" preserveAspectRatio="xMidYMid meet" fill="currentColor">'+''.join(paths)+'</svg>\n'
        (ROOT/'assets/icons'/f'{name}.svg').write_text(output)
        bounds=[min(b[0] for b in all_bounds),min(b[1] for b in all_bounds),max(b[2] for b in all_bounds),max(b[3] for b in all_bounds)]
        records.append({'asset':name,'iso7000':number,'sourceFile':str(source.relative_to(ROOT)),
                        'sourceSha256':hashlib.sha256(source.read_bytes()).hexdigest(),
                        'sourcePage':f'https://commons.wikimedia.org/wiki/File:ISO_7000_-_Ref-No_{number}.svg',
                        'author':'Mrmw','license':'CC0-1.0','canvas':[200,200],
                        'conversion':'Strip registration marks; normalize paths and expand strokes; no nonuniform scaling',
                        'adaptations':{'airflowArrowAddedStroke':4,'filledFanBlades':name=='fan','independentComponentFills':True},
                        'bounds':[bounds[0],200-bounds[3],bounds[2],200-bounds[1]]})
        font.close()
(SOURCE/'manifest.json').write_text(json.dumps(records,indent=2)+'\n')
print('Imported',len(records),'ISO-symbol assets with unchanged square proportions')
