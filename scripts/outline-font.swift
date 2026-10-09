import Foundation
import CoreGraphics
import CoreText
let root = "assets/icons"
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

let url = URL(fileURLWithPath:"assets/fonts/NotoSansJP-Light.ttf") as CFURL
let descriptors = CTFontManagerCreateFontDescriptorsFromURL(url)! as! [CTFontDescriptor]
let monoURL = URL(fileURLWithPath:"assets/fonts/CrownMono-Light.ttf") as CFURL
let monoDescriptors = CTFontManagerCreateFontDescriptorsFromURL(monoURL)! as! [CTFontDescriptor]
func lettering(_ text:String,_ size:Double,_ w:Double,_ h:Double)->[CGPath] {
 let japanese=CTFontCreateWithFontDescriptor(descriptors[0],size,nil)
 let mono=CTFontCreateWithFontDescriptor(monoDescriptors[0],size,nil)
 let baseline=(h+CTFontGetCapHeight(japanese))/2
 var entries=[(CGFont,CGGlyph,CGSize,CGPath?)]();var total:Double=0
 for character in text.utf16 {
  let font="0123456789.-".utf16.contains(character) ? mono : japanese
  var code=character;var glyph:CGGlyph=0
  precondition(CTFontGetGlyphsForCharacters(font,&code,&glyph,1),"Missing font glyph")
  var advance=CGSize.zero
  CTFontGetAdvancesForGlyphs(font,.horizontal,&glyph,&advance,1)
  entries.append((CTFontCopyGraphicsFont(font,nil),glyph,advance,CTFontCreatePathForGlyph(font,glyph,nil)))
  total+=advance.width
 }
 var x=(w-total)/2;var result=[CGPath]()
 for (_,_,advance,path) in entries {
  if let path=path {result.append(transformed(path,CGAffineTransform(a:1,b:0,c:0,d:-1,tx:x,ty:baseline)))}
  x+=advance.width
 }
 return result
}
for (name,text,size,w,h) in [("dual","DUAL",28.0,80.0,52.0),("ac","A / C",28,80,52),("low","LO",28,64,44),("medium","M",28,64,44),("high","HI",28,64,44),("title","エアコン",56,228,64),("outside","外気温",33,104,46),("degrees","℃",36,40,40),("numeral-minus","-",40,24,40),("numeral-decimal",".",40,24,40),("temp-label","TEMP",26,80,40),("temperature-13","13℃",40,90,40),("temperature-17","17℃",40,90,40),("temperature-24","24℃",40,90,40)] {
 try save(name,w,h,lettering(text,size,w,h))
}
for digit in 0...9 {try save("numeral-\(digit)",24,40,lettering(String(digit),40,24,40))}
print("Exported Noto Sans JP Light outlines with shared font sizes and baselines")
