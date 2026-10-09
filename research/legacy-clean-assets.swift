import Foundation
import CoreGraphics
// Optical reconstruction from the measured, rectified contours in research/raw-traces.
// Filled paths are emitted for both SVG and native Android. No raster / font dependency.
let root = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "assets/icons"
try FileManager.default.createDirectory(atPath:root,withIntermediateDirectories:true)
func line(_ pts:[(Double,Double)], closed:Bool=false)->CGPath {
 let p=CGMutablePath();p.move(to:CGPoint(x:pts[0].0,y:pts[0].1))
 for (x,y) in pts.dropFirst(){p.addLine(to:CGPoint(x:x,y:y))}
 if closed {p.closeSubpath()};return p
}
func stroke(_ p:CGPath,_ width:Double,_ cap:CGLineCap = .butt,_ join:CGLineJoin = .miter)->CGPath {p.copy(strokingWithWidth:width,lineCap:cap,lineJoin:join,miterLimit:3)}
func circle(_ x:Double,_ y:Double,_ r:Double)->CGPath {CGPath(ellipseIn:CGRect(x:x-r,y:y-r,width:r*2,height:r*2),transform:nil)}
func oval(_ x:Double,_ y:Double,_ rx:Double,_ ry:Double)->CGPath {CGPath(ellipseIn:CGRect(x:x-rx,y:y-ry,width:rx*2,height:ry*2),transform:nil)}
func curve(_ builder:(CGMutablePath)->Void)->CGPath {let p=CGMutablePath();builder(p);return p}
func n(_ v:CGFloat)->String {String(format:"%.3f",Double(v))}
func d(_ path:CGPath)->String {
 var result=""
 path.applyWithBlock { ref in
  let e=ref.pointee
  func xy(_ i:Int)->String {n(e.points[i].x)+" "+n(e.points[i].y)}
  switch e.type {
   case .moveToPoint: result += "M"+xy(0)
   case .addLineToPoint: result += "L"+xy(0)
   case .addQuadCurveToPoint: result += "Q"+xy(0)+" "+xy(1)
   case .addCurveToPoint: result += "C"+xy(0)+" "+xy(1)+" "+xy(2)
   case .closeSubpath: result += "Z"
   @unknown default: break
  }
 }
 return result
}
func save(_ name:String,_ w:Double,_ h:Double,_ paths:[CGPath]) throws {
 let data="<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 \(Int(w)) \(Int(h))\" fill=\"currentColor\">"+paths.map{"<path fill-rule=\"nonzero\" d=\""+d($0)+"\"/>"}.joined()+"</svg>\n"
 try data.write(toFile:root+"/"+name+".svg",atomically:true,encoding:.utf8)
}
func transformed(_ p:CGPath,_ t:CGAffineTransform)->CGPath {var t=t;return p.copy(using:&t)!}
// Same occupant and arrows in all four modes. Dimensions fit the photograph's silhouette.
let occupant=stroke(line([(24.8,42.5),(36.1,31.3),(50.1,35.5),(57.7,21.5)]),7.8,.round,.round)
let head=circle(60.8,9.8,4.5)
let faceArrow=line([(29,7.6),(38,7.6),(38,5.3),(44.5,9.8),(38,14.3),(38,12),(29,12)],closed:true)
let feetArrow=line([(16.5,14),(22.7,14),(22.7,24),(27,24),(19.6,32.5),(12.2,24),(16.5,24)],closed:true)
let windscreen=stroke(curve {p in
 p.move(to:CGPoint(x:26.5,y:7.6));p.addQuadCurve(to:CGPoint(x:48,y:7.6),control:CGPoint(x:37.25,y:1.6))
 p.addLine(to:CGPoint(x:43.6,y:20));p.addQuadCurve(to:CGPoint(x:30.9,y:20),control:CGPoint(x:37.25,y:22));p.closeSubpath()
},1.25,.round,.round)
var demist=[windscreen]
for x in [32.1,37.3,42.5] {
 let p=curve {p in
  p.move(to:CGPoint(x:x,y:24));p.addCurve(to:CGPoint(x:x,y:16),control1:CGPoint(x:x+3,y:21.5),control2:CGPoint(x:x-3,y:18.5));p.addLine(to:CGPoint(x:x,y:12.8))
 }
 demist.append(stroke(p,1.5,.round,.round))
 demist.append(line([(x-2.1,13.5),(x,10.5),(x+2.1,13.5)],closed:true))
}
// climate3.jpg: compact vertical glyph band with 12+ units of top clearance.
// Bake placement into shared SVG/native paths rather than adding browser-only padding.
let ventTransform=CGAffineTransform(a:1,b:0,c:0,d:0.76,tx:-3,ty:8.1)
func vent(_ paths:[CGPath])->[CGPath] {paths.map{transformed($0,ventTransform)}}
try save("face",80,52,vent([occupant,head,faceArrow]))
try save("face-feet",80,52,vent([occupant,head,faceArrow,feetArrow]))
try save("feet",80,52,vent([occupant,head,feetArrow]))
try save("feet-defrost",80,52,vent([occupant,head,feetArrow]+demist))
// Four congruent curved blades, optically matched to the recovered pinwheel, not generic petals.
let blade=curve {p in
 p.move(to:CGPoint(x:29,y:31));p.addCurve(to:CGPoint(x:21,y:29),control1:CGPoint(x:27,y:29),control2:CGPoint(x:24,y:31))
 p.addCurve(to:CGPoint(x:12,y:18),control1:CGPoint(x:16,y:27),control2:CGPoint(x:12,y:23))
 p.addCurve(to:CGPoint(x:25,y:5.5),control1:CGPoint(x:12,y:11),control2:CGPoint(x:20,y:5.5))
 p.addCurve(to:CGPoint(x:32,y:12),control1:CGPoint(x:28,y:5.5),control2:CGPoint(x:32,y:9))
 p.addCurve(to:CGPoint(x:28,y:19),control1:CGPoint(x:32,y:15),control2:CGPoint(x:28,y:15))
 p.addCurve(to:CGPoint(x:31,y:27),control1:CGPoint(x:27,y:23),control2:CGPoint(x:28,y:25))
 p.addLine(to:CGPoint(x:33,y:31));p.closeSubpath()
}
var blades=[CGPath]()
for i in 0..<4 {
 let angle=Double(i)*Double.pi/2
 let t=CGAffineTransform(translationX:31,y:32).rotated(by:angle).translatedBy(x:-31,y:-32)
 blades.append(transformed(blade,t))
}
try save("fan",64,64,blades+[circle(31,32,3.3)])
try save("step",64,44,[line([(28.3,17),(35.3,17),(35.3,26),(28.3,26)],closed:true)])
let small=CGAffineTransform(a:0.59,b:0,c:0,d:0.72,tx:-10,ty:1)
try save("climate",52,48,[occupant,head,faceArrow].map{transformed($0,small)})
print("Built climate icon geometry; run outline-font.swift for font-derived lettering")
