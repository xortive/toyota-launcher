"""Trace reference LCD silhouettes; no substitute icon library or system fonts.
Pure stdlib image sampling, perspective rectification and marching-squares contours.
Input RGBA data is emitted by reference-pixels.swift from the supplied JPGs.
"""
from pathlib import Path
import math, json
ROOT=Path(__file__).resolve().parents[1]
A=ROOT/'research/raw-traces'
A.mkdir(parents=True, exist_ok=True)
R=ROOT/'research'

def solve(a,b):
 a=[list(row)+[v] for row,v in zip(a,b)]
 for i in range(len(b)):
  pivot=max(range(i,len(b)),key=lambda j:abs(a[j][i]));a[i],a[pivot]=a[pivot],a[i]
  k=a[i][i];a[i]=[v/k for v in a[i]]
  for j in range(len(b)):
   if j!=i:
    k=a[j][i];a[j]=[v-k*u for v,u in zip(a[j],a[i])]
 return [row[-1] for row in a]

def projective(corners,w,h):
 rows=[];rhs=[]
 for (u,v),(x,y) in zip([(0,0),(w,0),(w,h),(0,h)],corners):
  rows += [[u,v,1,0,0,0,-x*u,-x*v],[0,0,0,u,v,1,-y*u,-y*v]];rhs += [x,y]
 return solve(rows,rhs)

class Image:
 def __init__(self,name):
  self.w,self.h=map(int,(R/(name+'.size')).read_text().split());self.data=(R/(name+'.rgba')).read_bytes()
 def raw_sample(self,x,y):
  x=max(0,min(self.w-1.001,x));y=max(0,min(self.h-1.001,y));ix,iy=int(x),int(y);fx,fy=x-ix,y-iy
  # CoreGraphics data from reference-pixels.swift is in source top-down order.
  def at(x,y,c):return self.data[(y*self.w+x)*4+c]
  return [at(ix,iy,c)*(1-fx)*(1-fy)+at(ix+1,iy,c)*fx*(1-fy)+at(ix,iy+1,c)*(1-fx)*fy+at(ix+1,iy+1,c)*fx*fy for c in range(3)]

 def sample(self,x,y):
  # Subpixel low-pass suppresses JPEG/LCD scan noise without changing geometry.
  samples=[(self.raw_sample(x+dx,y+dy),weight) for dx,dy,weight in [(0,0,4),(-.45,0,1),(.45,0,1),(0,-.45,1),(0,.45,1)]]
  return [sum(rgb[c]*weight for rgb,weight in samples)/8 for c in range(3)]

def rdp(points,tolerance):
 if len(points)<3:return points
 x,y=points[0];u,v=points[-1];den=math.hypot(u-x,v-y)
 ds=[abs((v-y)*a-(u-x)*b+u*y-v*x)/den if den else math.hypot(a-x,b-y) for a,b in points]
 i=max(range(len(ds)),key=ds.__getitem__)
 if ds[i]<=tolerance:return [points[0],points[-1]]
 return rdp(points[:i+1],tolerance)[:-1]+rdp(points[i:],tolerance)

def trace(name,image,corners,w,h,kind='white',threshold=130,trim=0,minimum_area=1.1):
 im=Image(image);m=projective(corners,w,h);step=.25;nx=int(w/step)+1;ny=int(h/step)+1
 def field(x,y):
  if x<trim or x>w-trim or y<trim or y>h-trim:return -100
  d=m[6]*x+m[7]*y+1;px=(m[0]*x+m[1]*y+m[2])/d;py=(m[3]*x+m[4]*y+m[5])/d
  r,g,b=im.sample(px,py);lum=(r+g+b)/3
  return lum-threshold if kind=='white' else threshold-lum
 grid=[[field(x*step,y*step) for x in range(nx)] for y in range(ny)]
 segments=[]
 for y in range(ny-1):
  for x in range(nx-1):
   vs=[grid[y][x],grid[y][x+1],grid[y+1][x+1],grid[y+1][x]]
   ps=[(x*step,y*step),((x+1)*step,y*step),((x+1)*step,(y+1)*step),(x*step,(y+1)*step)]
   crossings=[]
   for i in range(4):
    j=(i+1)%4
    if (vs[i]>0)!=(vs[j]>0):
     t=vs[i]/(vs[i]-vs[j]);crossings.append((ps[i][0]+t*(ps[j][0]-ps[i][0]),ps[i][1]+t*(ps[j][1]-ps[i][1])))
   if len(crossings)==2:segments.append(crossings)
   elif len(crossings)==4:
    segments += [crossings[:2],crossings[2:]]
 def key(p):return (round(p[0],5),round(p[1],5))
 adj={};edges={}
 for i,(a,b) in enumerate(segments):
  a,b=key(a),key(b);edges[i]=(a,b);adj.setdefault(a,[]).append(i);adj.setdefault(b,[]).append(i)
 used=set();contours=[]
 for i,(a,b) in edges.items():
  if i in used:continue
  used.add(i);loop=[a,b];cur=b
  while cur!=a:
   choices=[n for n in adj.get(cur,[]) if n not in used]
   if not choices:break
   n=choices[0];used.add(n);p,q=edges[n];cur=q if p==cur else p;loop.append(cur)
  if cur!=a:continue
  area=abs(sum(p[0]*q[1]-q[0]*p[1] for p,q in zip(loop,loop[1:]))/2)
  if area<minimum_area:continue
  if name == 'temperature-24' and min(point[0] for point in loop) > 115:continue  # JPEG speck at right crop margin
  # Split closed loop before simplifying so holes and corners survive.
  half=len(loop)//2;loop=rdp(loop[:half+1],.12)[:-1]+rdp(loop[half:],.12)
  contours.append(loop)
 paths=[]
 for loop in contours:
  paths.append('M'+'L'.join(f'{x:.2f} {y:.2f}' for x,y in loop[:-1])+'Z')
 d=''.join(paths)
 svg=f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" fill="currentColor"><path fill-rule="evenodd" d="{d}"/></svg>\n'
 (A/(name+'.svg')).write_text(svg)
 print(name,len(contours),'contours')
 return {'asset':name,'source':image+'.jpg','corners':corners,'viewBox':[w,h],'threshold':threshold,'polarity':kind}

records=[]
def add(*a,**kw):records.append(trace(*a,**kw))
# Quads are measured from climate.jpg. Rectify each touch target independently.
add('face','climate',[(239,209),(308,208),(308,252),(237,253)],80,52,'dark',66,trim=6)
add('face-feet','climate',[(320,209),(389,208),(392,251),(320,252)],80,52,threshold=126,trim=6)
add('feet','climate',[(402,208),(471,207),(475,250),(404,251)],80,52,threshold=127,trim=6)
add('feet-defrost','climate',[(484,207),(553,206),(558,248),(487,250)],80,52,threshold=92,trim=5)
add('dual','climate',[(80,212),(146,212),(144,254),(75,254)],80,52,threshold=124,trim=8)
add('ac','climate',[(161,211),(229,211),(228,253),(158,254)],80,52,threshold=142,trim=6)
add('low','climate',[(132,334),(190,333),(187,372),(129,372)],64,44,threshold=143,trim=6)
add('medium','climate',[(285,333),(341,332),(343,370),(285,372)],64,44,threshold=145,trim=6)
add('high','climate',[(440,331),(495,331),(501,369),(443,370)],64,44,threshold=144,trim=6)
add('step','climate',[(208,334),(265,333),(266,371),(207,372)],64,44,threshold=147,trim=6)
add('fan','climate',[(299,284),(330,284),(330,315),(299,315)],64,64,'dark',76,minimum_area=4)
# Dark lettering in the first reference, preserving the photographed letterform proportions.
add('title','climate',[(252,134),(366,134),(366,166),(252,166)],228,64,'dark',35,minimum_area=5)
add('outside','climate',[(413,141),(465,140),(465,163),(413,164)],104,46,'dark',49,minimum_area=1.5)
add('climate','climate3',[(311,198),(337,200),(335,225),(310,222)],52,48,threshold=162,trim=4,minimum_area=1.1)
add('temperature-24','climate',[(492,143),(553,143),(553,164),(492,164)],122,42,'dark',57,trim=1,minimum_area=2)
add('temperature-13','climate2',[(467,105),(535,110),(532,137),(464,132)],136,54,threshold=85,minimum_area=2)
add('temperature-17','climate3',[(683,218),(748,223),(746,249),(681,244)],130,52,threshold=124,minimum_area=2)
(R/'traced-assets.json').write_text(json.dumps(records,indent=2)+'\n')
