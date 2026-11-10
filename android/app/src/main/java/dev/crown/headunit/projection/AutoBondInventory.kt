package dev.crown.headunit.projection

import dev.crown.headunit.media.BluetoothState
import dev.crown.headunit.media.BtDevice
import java.util.Locale

object AutoDeviceAddress {
    fun normalize(raw:String?):String? = raw?.uppercase(Locale.ROOT)?.let { value ->
        (if(value.matches(Regex("[0-9A-F]{12}")))value.chunked(2).joinToString(":") else value)
            .takeIf {it.matches(Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}"))}
    }
    fun identity(raw:String?)=normalize(raw)?.takeUnless {it in setOf("02:00:00:00:00:00","00:00:00:00:00:00","FF:FF:FF:FF:FF:FF")}
}
data class AutoBondRoster(val known:Boolean=false,val localAddress:String?=null,val devices:List<BtDevice> = emptyList()) {
    override fun toString()="AutoBondRoster(known=$known,count=${devices.size})"
}
data class AutoDeviceInventory(val control:BluetoothState,val devices:List<BtDevice>,val complete:Boolean) {
    override fun toString()="AutoDeviceInventory(complete=$complete,count=${devices.size})"
    companion object {
        fun reconcile(fyt:BluetoothState,framework:AutoBondRoster):AutoDeviceInventory {
            val fytDevices=if(fyt.connected)fyt.devices.values.filter {it.paired} else emptyList()
            val platform=if(framework.known)framework.devices.filter {it.paired} else emptyList()
            val local=AutoDeviceAddress.identity(fyt.localAddress)
            val same=fyt.connected && framework.known && local!=null && local==AutoDeviceAddress.identity(framework.localAddress)
            val candidates=if(same)platform.map {device ->
                val old=fytDevices.firstOrNull {AutoDeviceAddress.normalize(it.address)==AutoDeviceAddress.normalize(device.address)}
                if(device.name.isBlank() && old!=null)device.copy(name=old.name) else device
            } else fytDevices+platform
            return AutoDeviceInventory(fyt,candidates,same)
        }
    }
}

/** One live read at a time. Timeout retires its result; it does not start a replacement for a still-running read. */
class AutoBondRefresh(private val execute:(()->Unit)->Unit,private val dispatch:(()->Unit)->Unit,
    private val schedule:(Long,()->Unit)->Unit,private val cancelTimer:()->Unit,
    private val inspect:()->AutoBondRoster,private val publish:(AutoBondRoster)->Unit) {
    private var busy=false
    private var closed=false
    private var generation=0L
    fun refresh():Boolean {
        if(closed || busy)return false
        busy=true;val lease=++generation
        publish(AutoBondRoster())
        schedule(2000) {if(!closed && generation==lease) {generation++;publish(AutoBondRoster())}}
        execute {
            val result=runCatching(inspect).getOrDefault(AutoBondRoster())
            dispatch {
                busy=false
                if(!closed && generation==lease) {cancelTimer();publish(result)}
            }
        }
        return true
    }
    fun close() {closed=true;generation++;cancelTimer()}
}
