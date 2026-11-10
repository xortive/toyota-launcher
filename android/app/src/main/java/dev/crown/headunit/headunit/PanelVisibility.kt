package dev.crown.headunit.headunit

/** FYT panel blanking and Android display sleep are independent observations. */
class PanelVisibility {
    private var blanked:Boolean?=null
    private var screenOn:Boolean?=null
    val visible get()=blanked!=true && screenOn!=false
    fun observe(code:Int,value:Int):Boolean? {
        if(value !in 0..1)return null
        when(code) {
            3 -> blanked=value==1
            168 -> screenOn=value==1
            else -> return null
        }
        return visible
    }
}
