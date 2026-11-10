package dev.crown.headunit.projection

/** Headunit identity is separate from vehicle identity. A CAN profile is not a VIN or model year. */
class AutoReceiverIdentity(
    val headUnitMake:String,val headUnitModel:String,val headUnitSoftwareBuild:String,
    val headUnitSoftwareVersion:String,val displayName:String, val vehicleId:String
) {
    fun arguments(driverSide:Int):Array<Any> {
        require(driverSide in 0..1)
        // Unknown vehicle make/model/year remain empty. Native media during VR is not established.
        return arrayOf("","","",vehicleId,driverSide,headUnitMake,headUnitModel,
            headUnitSoftwareBuild,headUnitSoftwareVersion,false,0,displayName)
    }
    companion object {
        /** Android's unknown markers are not a reported manufacturer/model/build. */
        fun reported(value:String?)=value?.trim()?.takeUnless { it.isEmpty() || it.equals("unknown",true) || it.equals("null",true) }.orEmpty()
    }
}
