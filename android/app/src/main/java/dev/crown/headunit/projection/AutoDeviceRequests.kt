package dev.crown.headunit.projection

import dev.crown.headunit.media.BluetoothState

data class AutoDevice(val id:Int,val address:String,val name:String) {
    override fun toString()="AutoDevice(id=$id)"
}
data class AutoDeviceList(val devices:List<AutoDevice>,val final:Boolean)
data class AutoSwitchRequest(val id:Int,val name:String,val original:Any)
enum class AutoSwitchStatus(val code:Int) {
    OK(0),NO_RFCOMM(-1),BT_CLOSED_BEFORE_START(-2),BT_CLOSED_AFTER_START(-3),INCOMPATIBLE_PHONE(-4),
    WIFI_FAILED(-5),MULTIPLE_REQUESTS(-6),INTERNAL_ERROR(-7),INVALID_REQUEST(-8),TIMEOUT(-9)
}

/** IDs belong to one GAL session and never depend on iteration order or a possibly duplicated name. */
class AutoDeviceCatalog {
    private val ids=mutableMapOf<String,Int>()
    private var issued=emptyMap<Int,AutoDevice>()
    private var next=1
    private fun paired(inventory:AutoDeviceInventory)=inventory.devices.filter {it.paired}
        .mapNotNull { device -> AutoDeviceAddress.normalize(device.address)?.let { it to device.name } }.distinctBy {it.first}.sortedBy {it.first}
    fun list(inventory:AutoDeviceInventory):AutoDeviceList {
        val pairs=paired(inventory)
        val raw=pairs.mapNotNull { (address,name) ->
            val id=ids[address] ?: if(next<=8192)next++.also {ids[address]=it} else return@mapNotNull null
            val label=name.codePoints().filter { !Character.isISOControl(it) }.limit(128).toArray().let {String(it,0,it.size)}.trim().ifBlank {"Paired phone"}
            AutoDevice(id,address,label)
        }
        val counts=raw.groupingBy {it.name}.eachCount()
        val devices=raw.map { device ->
            if(counts[device.name]==1)device else {
                val suffix=" · ${device.id}"
                val prefix=device.name.codePoints().limit((128-suffix.length).toLong()).toArray().let {String(it,0,it.size)}
                device.copy(name=prefix+suffix)
            }
        }
        issued=devices.associateBy {it.id}
        // These are Crown payload/lifetime bounds, not claimed hardware capacities.
        return AutoDeviceList(devices,inventory.complete && devices.size==pairs.size)
    }
    fun resolve(id:Int,inventory:AutoDeviceInventory):AutoDevice? = issued[id]?.takeIf { device -> paired(inventory).any {it.first==device.address} }
    fun retire() {issued=emptyMap()}
}

/** Serialized by the session owner. A backend completion is not trusted after retirement or loss of the target link. */
class AutoDeviceRequests(private val source:()->AutoDeviceInventory,private val active:()->Boolean,
    private val calling:()->Boolean,private val dispatch:(()->Unit)->Unit,
    private val publish:(AutoDeviceList)->Unit,private val reply:(AutoSwitchRequest,AutoSwitchStatus)->Unit,
    private val transfer:(AutoDevice,(AutoSwitchStatus)->Unit)->Unit,
    private val notice:(String?)->Unit) {
    private val catalog=AutoDeviceCatalog()
    private var generation=0L
    private var pending=false
    fun list() {if(active())publish(catalog.list(source()))}
    fun request(request:AutoSwitchRequest) {
        if(!active())return
        fun reject(status:AutoSwitchStatus,message:String) {reply(request,status);notice(message)}
        if(request.id<=0 || request.name.length>512 || catalog.resolve(request.id,source())==null) {
            reject(AutoSwitchStatus.INVALID_REQUEST,"Refresh the phone list and choose a paired phone");return
        }
        if(pending) {reject(AutoSwitchStatus.MULTIPLE_REQUESTS,"A phone switch is already in progress");return}
        if(calling()) {reject(AutoSwitchStatus.INTERNAL_ERROR,"Finish the call before switching phones");return}
        val inventory=source();val state=inventory.control
        if(!state.connected || state.powerOn==null) {reject(AutoSwitchStatus.INTERNAL_ERROR,"Bluetooth status is unavailable");return}
        if(state.powerOn==false) {reject(AutoSwitchStatus.BT_CLOSED_BEFORE_START,"Turn on Bluetooth before switching phones");return}
        val device=catalog.resolve(request.id,inventory) ?: return
        val lease=++generation;pending=true
        notice("Switching phone…")
        val done:(AutoSwitchStatus)->Unit={ status -> dispatch {
            if(active() && pending && generation==lease) {
                pending=false;generation++
                val latest=source();val live=latest.control
                val result=if(status==AutoSwitchStatus.OK && (calling() || !live.connected || live.powerOn!=true || !live.linked || live.address?.equals(device.address,true)!=true || catalog.resolve(request.id,latest)==null))
                    AutoSwitchStatus.INTERNAL_ERROR else status
                reply(request,result)
                notice(if(result==AutoSwitchStatus.OK)null else "Phone switch could not complete; choose the phone in Crown")
            }
        } }
        try {transfer(device,done)} catch(_:Exception) {done(AutoSwitchStatus.INTERNAL_ERROR)}
    }
    fun retire() {generation++;pending=false;catalog.retire()}
}
