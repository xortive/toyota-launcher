import AppKit
import Foundation
let root=URL(fileURLWithPath:#filePath).deletingLastPathComponent().deletingLastPathComponent().path
let assetRoot = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : root+"/assets/icons"
let outputPath = CommandLine.arguments.count > 2 ? CommandLine.arguments[2] : root+"/research/clean-preview.png"
let names = CommandLine.arguments.count > 3 && CommandLine.arguments[3] == "numerals" ? (0...9).map{"numeral-\($0)"} : ["face","face-feet","feet","feet-defrost","fan","dual","ac","low","medium","high","step","title","outside","climate","temperature-24","temperature-13","temperature-17"]
let w=1280,h=((names.count+4)/5)*200+50
let rep=NSBitmapImageRep(bitmapDataPlanes:nil,pixelsWide:w,pixelsHigh:h,bitsPerSample:8,samplesPerPixel:4,hasAlpha:true,isPlanar:false,colorSpaceName:.deviceRGB,bytesPerRow:w*4,bitsPerPixel:32)!
let c=CGContext(data:rep.bitmapData,width:w,height:h,bitsPerComponent:8,bytesPerRow:w*4,space:CGColorSpaceCreateDeviceRGB(),bitmapInfo:CGImageAlphaInfo.premultipliedLast.rawValue)!
c.setFillColor(CGColor(red:0.80,green:0.77,blue:0.71,alpha:1));c.fill(CGRect(x:0,y:0,width:w,height:h))
let pathRE=try! NSRegularExpression(pattern:"d=\"([^\"]+)\"")
let boxRE=try! NSRegularExpression(pattern:"viewBox=\"0 0 ([0-9.]+) ([0-9.]+)\"")
let tokensRE=try! NSRegularExpression(pattern:"[MLQCZ]|-?[0-9]+(?:\\.[0-9]+)?")
for (i,name) in names.enumerated() {
 let svg=try! String(contentsOfFile:assetRoot+"/"+name+".svg",encoding:.utf8) as NSString
 let box=boxRE.firstMatch(in:svg as String,range:NSRange(location:0,length:svg.length))!
 let bw=Double(svg.substring(with:box.range(at:1)))!,bh=Double(svg.substring(with:box.range(at:2)))!
 let x=Double(i%5)*250+15,y=Double(h)-Double(i/5)*200-165
 let dark = !["title","fan","climate","temperature-24","temperature-13","temperature-17"].contains(name)
 c.setFillColor(dark ? CGColor(red:0.20,green:0.36,blue:0.47,alpha:1):CGColor(red:0.80,green:0.77,blue:0.71,alpha:1));c.fill(CGRect(x:x,y:y,width:220,height:150))
 c.saveGState();let scale=min(220/bw,150/bh)
 c.translateBy(x:x+(220-bw*scale)/2,y:y+(150+bh*scale)/2);c.scaleBy(x:scale,y:-scale)
 c.setFillColor(dark ? CGColor(red:0.94,green:0.93,blue:0.86,alpha:1):CGColor(red:0.15,green:0.23,blue:0.30,alpha:1))
 for m in pathRE.matches(in:svg as String,range:NSRange(location:0,length:svg.length)) {
  let d=svg.substring(with:m.range(at:1)) as NSString
  let ts=tokensRE.matches(in:d as String,range:NSRange(location:0,length:d.length)).map{d.substring(with:$0.range)}
  let path=CGMutablePath();var j=0
  while j<ts.count {
   let op=ts[j];j+=1
   if op=="Z" {path.closeSubpath();continue}
   let count = op == "C" ? 6 : op == "Q" ? 4 : 2
   if j+count>ts.count {break}
   func point(_ offset:Int)->CGPoint {CGPoint(x:Double(ts[j+offset])!,y:Double(ts[j+offset+1])!)}
   switch op {
    case "M": path.move(to:point(0))
    case "L": path.addLine(to:point(0))
    case "Q": path.addQuadCurve(to:point(2),control:point(0))
    case "C": path.addCurve(to:point(4),control1:point(0),control2:point(2))
    default: break
   }
   j+=count
  }
  c.addPath(path);c.drawPath(using:(svg as String).contains("fill-rule=\"evenodd\"") ? .eoFill : .fill)
 }
 c.restoreGState()
 NSGraphicsContext.saveGraphicsState();NSGraphicsContext.current=NSGraphicsContext(cgContext:c,flipped:false)
 (name as NSString).draw(at:CGPoint(x:x,y:y-26),withAttributes:[.font:NSFont.systemFont(ofSize:17),.foregroundColor:NSColor.black])
 NSGraphicsContext.restoreGraphicsState()
}
try rep.representation(using:.png,properties:[:])!.write(to:URL(fileURLWithPath:outputPath))
