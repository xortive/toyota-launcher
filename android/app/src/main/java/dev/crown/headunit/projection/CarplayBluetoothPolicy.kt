package dev.crown.headunit.projection

import java.util.Locale

/** Android RFCOMM is the OEM type=0 branch; other types use the native external FYT route. */
object CarplayBluetoothPolicy {
    const val UUID="00000000-deca-fade-deca-deafdecacafe"
    const val ALTERNATE_UUID="fecacade-afde-cade-defa-cade00000000"
    fun internal(type:Int)=type==0
    fun needsAdvertisement(wireless:Boolean,linked:Boolean,address:String?)=wireless && linked && !address.isNullOrBlank()
    fun supports(uuids:Collection<String>)=uuids.any { it.equals(UUID,true) || it.equals(ALTERNATE_UUID,true) }
    fun advertisement(uuids:Collection<String>):List<String> {
        if(!supports(uuids))return emptyList()
        return listOf("IB","US")+uuids.map { "UU"+it.replace("-","").uppercase(Locale.ROOT) }+"UE"
    }
    data class CutCommand(val code:Int,val values:List<Int>?,val strings:List<String>?)
    fun cut(active:Boolean,multiDevice:Boolean,address:String?,phoneState:Int,wasCut:Boolean):CutCommand? {
        if(active) {
            if(phoneState==0)return null
            if(multiDevice && address.isNullOrBlank())return null
            return CutCommand(13,listOf(1),if(multiDevice)listOf(address!!.replace(":","")) else null)
        }
        if(!wasCut)return null
        if(multiDevice)return if(address.isNullOrBlank())null else CutCommand(24,null,listOf(""))
        return CutCommand(13,listOf(0),null)
    }
}
