import AppKit
let root=URL(fileURLWithPath:#filePath).deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("research").path
let im=NSImage(contentsOfFile:"/Users/malonso/Downloads/climate.jpg")!
let cg=NSBitmapImageRep(data:im.tiffRepresentation!)!.cgImage!
let crops:[(String,CGRect)] = [("modes",CGRect(x:74,y:202,width:489,height:59)),("fan",CGRect(x:123,y:283,width:383,height:96)),("header",CGRect(x:255,y:130,width:302,height:38))]
for (name,rect) in crops {
 let crop=cg.cropping(to:rect)!
 let w=crop.width*4,h=crop.height*4
 let rep=NSBitmapImageRep(bitmapDataPlanes:nil,pixelsWide:w,pixelsHigh:h,bitsPerSample:8,samplesPerPixel:4,hasAlpha:true,isPlanar:false,colorSpaceName:.deviceRGB,bytesPerRow:w*4,bitsPerPixel:32)!
 let c=CGContext(data:rep.bitmapData,width:w,height:h,bitsPerComponent:8,bytesPerRow:w*4,space:CGColorSpaceCreateDeviceRGB(),bitmapInfo:CGImageAlphaInfo.premultipliedLast.rawValue)!
 c.interpolationQuality = .none
 c.draw(crop,in:CGRect(x:0,y:0,width:w,height:h))
 try rep.representation(using:.png,properties:[:])!.write(to:URL(fileURLWithPath:root+"/reference-"+name+".png"))
}
