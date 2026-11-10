package dev.crown.headunit.media

import dev.crown.headunit.model.PhoneState
import java.util.Locale

private fun validMac(value:String?):String? {
    val raw=value?.uppercase(Locale.ROOT) ?: return null
    val mac=if(raw.matches(Regex("[0-9A-F]{12}")))raw.chunked(2).joinToString(":") else raw
    return mac.takeIf { it.matches(Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}")) }
}
data class RadioState(val connected:Boolean=false,val values:Map<Int,Int> = emptyMap(),
    val presets:Map<Int,Int> = emptyMap(),val presetNames:Map<Int,String> = emptyMap(),val station:String="",val text:String="",
    val minimum:Int?=null,val maximum:Int?=null,val step:Int?=null,
    val issue:String?=null,val receivedStereo:Boolean?=null,val trafficProgramme:Boolean?=null,
    val trafficAnnouncement:Boolean?=null,val receivedProgrammeType:Int?=null,val nativeReady:Boolean?=null) {
    val band get()=values[0]
    val fm get()=band?.let { it in 65536..65538 }
    val bandName get()=when(band) { 0->"AM1";1->"AM2";65536->"FM1";65537->"FM2";65538->"FM3";else->"Radio" }
    val frequency get()=values[1]
    val ready get()=connected && nativeReady!=false && band!=null
    val presetOffset get()=when(val b=band) { 0,1 -> b!!*6;65536,65537,65538 -> 65536+(b!!-65536)*6;else->null }
    fun formatFrequency(value:Int?=frequency):String=if(value==null || value<=0) "—" else if(fm==true) String.format(Locale.US,"%.2f",value/100.0) else value.toString()
    fun apply(code:Int,ints:IntArray?,strings:Array<String>?):RadioState {
        val n=ints?.firstOrNull()
        return when(code) {
            0 -> if(n!=null) copy(values=(if(n!=band) values-3 else values)+(0 to n)).let { if(n!=band)it.clearReception() else it } else this
            1 -> if(n!=null) copy(values=(if(presets[values[3]]!=n) values-3 else values)+(1 to n)).let { if(n!=frequency)it.clearReception() else it } else this
            4 -> if(ints!=null && ints.size>=2 && (ints[0] in 0..11 || ints[0] in 65536..65553)) copy(presets=presets+(ints[0] to ints[1])) else this
            14 -> if(n!=null && !strings.isNullOrEmpty()) copy(presetNames=presetNames+(n to strings[0])) else this
            13 -> copy(text=strings?.firstOrNull().orEmpty())
            26 -> copy(station=strings?.firstOrNull().orEmpty())
            16 -> if(ints!=null && ints.size>=4 && ints[0]<ints[1] && ints[2]>0) copy(minimum=ints[0],maximum=ints[1],step=ints[2]) else this
            else -> if(n!=null) copy(values=values+(code to n)) else this
        }
    }
    private fun clearReception()=copy(receivedStereo=null,trafficProgramme=null,trafficAnnouncement=null,receivedProgrammeType=null)
    fun nativeFrequency(value:Float):Int? {
        if(!value.isFinite() || value<=0) return null
        val frequency=if(value<200)(value*100+0.5f).toInt() else value.toInt()
        val low=minimum ?: return null; val high=maximum ?: return null
        return frequency.takeIf { it in low..high }
    }
    fun directFrequency(input:String):Int? {
        val number=input.trim().toBigDecimalOrNull() ?: return null
        val scaled=if(fm==true) number.multiply(100.toBigDecimal()) else number
        val value=runCatching { scaled.intValueExact() }.getOrNull() ?: return null
        val low=minimum ?: return null; val high=maximum ?: return null; val increment=step ?: return null
        return value.takeIf { it in low..high && (it-low)%increment==0 }
    }
}
data class BtDevice(val address:String,val name:String,val paired:Boolean)
data class Contact(val name:String,val number:String)
data class RecentCall(val type:Int,val name:String,val number:String,val date:String)
data class BluetoothState(val connected:Boolean=false,val phone:PhoneState=PhoneState(),val address:String?=null,val name:String="",
    val title:String="",val artist:String="",val album:String="",val values:Map<Int,Int> = emptyMap(),
    val localName:String="",val localAddress:String?=null,val pin:String="",val devices:Map<String,BtDevice> = emptyMap(),
    val contacts:List<Contact> = emptyList(),val recents:List<RecentCall> = emptyList(),val discovering:Boolean=false,val syncMessage:String="",
    val durationMs:Int?=null,val positionMs:Int?=null,val artworkPath:String?=null,val artworkVersion:Long=0,
    val codecId:Int?=null,val assistantActive:Boolean?=null) {
    val linked get()=connected && phone.phase in listOf(2,3,4,5,7)
    val musicConnected get()=connected && phone.phase!=0 && values[34]==2
    val playing get()=connected && phone.phase!=0 && values[13]==1
    val batteryLevel get()=values[44]?.takeIf { it in 0..5 }
    val signalLevel get()=values[45]?.takeIf { it in 0..5 }
    val powerOn get()=when(values[31]) { 0->false;1->true;else->null }
    val elapsedMs get()=positionMs?.takeIf { durationMs==null || it<=durationMs }
    val codecLabel get()=BluetoothMediaFeedback.codec(codecId)
    fun clearMedia()=copy(title="",artist="",album="",durationMs=null,positionMs=null,artworkPath=null,
        artworkVersion=artworkVersion+1,codecId=null,assistantActive=null,values=values-13-34-43-47-2-28)
    fun apply(code:Int,ints:IntArray?,strings:Array<String>?):BluetoothState {
        val n=if(code==44 || code==45) (strings?.firstOrNull()?.toIntOrNull() ?: ints?.firstOrNull())?.takeIf { it in 0..5 } else ints?.firstOrNull(); val s=strings?.firstOrNull().orEmpty()
        val base=copy(phone=phone.apply(code,ints,strings),values=if(n==null) { if(code==44 || code==45) values-code else values } else values+(code to n))
        return when(code) {
            0->if(phone.phase==0)this else base.copy(title=s.take(4096)).let { if(s.take(4096)!=title)it.copy(durationMs=null,positionMs=null,artworkPath=null,artworkVersion=artworkVersion+1,values=it.values-2-28) else it }
            1->if(phone.phase==0)this else base.copy(artist=s.take(4096))
            26->if(phone.phase==0)this else base.copy(album=s.take(4096))
            2->if(phone.phase==0)this else base.copy(durationMs=BluetoothMediaFeedback.duration(n))
            28->if(phone.phase==0)this else base.copy(positionMs=BluetoothMediaFeedback.position(n))
            43->if(phone.phase==0)this else base.copy(assistantActive=when(n){0->false;1->true;else->null})
            47->if(phone.phase==0)this else base.copy(codecId=n?.takeIf { it>=0 })
            51->if(phone.phase==0)this else base.copy(artworkPath=BluetoothMediaFeedback.artwork(strings?.firstOrNull()),artworkVersion=artworkVersion+1)
            31->if(n==0)base.clearMedia().copy(phone=PhoneState(phase=0,uncertainCall=phone.active)) else base
            9->if(base.phone.phase==0)base.clearMedia() else base
            34->if(n==0)base.clearMedia().copy(assistantActive=base.assistantActive,values=(base.values-13-47-2-28)+(34 to 0)) else base
            6->base.copy(address=validMac(s)).let { if(it.address!=address)it.clearMedia() else it }
            7->base.copy(name=s);14->base.copy(localAddress=validMac(s));15->base.copy(localName=s);16->base.copy(pin=s)
            5,24 -> {
                if(code==24 && strings==null) return base.copy(discovering=false)
                val mac=validMac(s) ?: return base
                if(strings==null || strings.size<2) return base
                val old=devices[mac]
                base.copy(devices=devices+(mac to BtDevice(mac,strings[1],code==5 || old?.paired==true)))
            }
            else->base
        }
    }
}
enum class AudioSource(val fytId:Int) { RADIO(1), BLUETOOTH(3), CARPLAY(10) }
enum class PhoneMode { BLUETOOTH, CARPLAY }
/** Pure policy: connection callbacks cannot select an audio source. */
class AudioPolicy(initial:AudioSource?=null) {
    @Volatile var selected=initial; private set
    @Volatile var calling=false; private set
    fun select(source:AudioSource):Boolean { if(calling) return false; selected=source; return true }
    fun call(active:Boolean):AudioSource? { val ended=calling && !active; calling=active; return if(ended) selected else null }
    fun projectionMayTakeAudio()=selected==AudioSource.CARPLAY && !calling
}

/** A selected source or remembered phone does not mean there is a live connection. */
fun BluetoothState.canDisconnectPhone(projectionConnected:Boolean,calling:Boolean):Boolean =
    !calling && (linked || musicConnected || projectionConnected)
