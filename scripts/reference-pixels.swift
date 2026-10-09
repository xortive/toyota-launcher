import AppKit
import Foundation
for path in CommandLine.arguments.dropFirst() {
 let im = NSImage(contentsOfFile:path)!
 let r = NSBitmapImageRep(data:im.tiffRepresentation!)!
 let cg = r.cgImage!
 let w = cg.width, h = cg.height
 var bytes = [UInt8](repeating:0,count:w*h*4)
 bytes.withUnsafeMutableBytes { ptr in
  let c = CGContext(data:ptr.baseAddress,width:w,height:h,bitsPerComponent:8,bytesPerRow:w*4,space:CGColorSpaceCreateDeviceRGB(),bitmapInfo:CGImageAlphaInfo.premultipliedLast.rawValue)!
  c.draw(cg,in:CGRect(x:0,y:0,width:w,height:h))
 }
 let stem = URL(fileURLWithPath:path).deletingPathExtension().lastPathComponent
 let out = URL(fileURLWithPath:#filePath).deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("research").appendingPathComponent(stem).path
 try Data(bytes).write(to:URL(fileURLWithPath:out+".rgba"))
 try "\(w) \(h)".write(toFile:out+".size",atomically:true,encoding:.utf8)
 print(stem,w,h)
}
