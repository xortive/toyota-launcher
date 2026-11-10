package dev.crown.headunit.projection

object ProjectionUsb {
    // Stock CarLink accepts Apple 05ac:12a8. Other Apple products include Macs and adapters.
    fun applePhone(vendor:Int,product:Int)=vendor==0x05ac && product==0x12a8
    fun applePhone(device:android.hardware.usb.UsbDevice)=applePhone(device.vendorId,device.productId)
    fun accessory(vendor:Int,product:Int)=vendor==0x18d1 && product in setOf(0x2d00,0x2d01,0x2d04,0x2d05)
    fun candidate(vendor:Int,product:Int,interfaceClasses:List<Int>):Boolean {
        if(vendor==0x05ac) return false
        if(accessory(vendor,product)) return true
        // Never issue accessory control transfers to hubs, storage, HID, audio or wireless adapters.
        return interfaceClasses.isNotEmpty() && interfaceClasses.any { it in setOf(6,255) } &&
            interfaceClasses.none { it in setOf(1,3,8,9,224) }
    }
}
