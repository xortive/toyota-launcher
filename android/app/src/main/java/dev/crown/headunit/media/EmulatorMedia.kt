package dev.crown.headunit.media

import dev.crown.headunit.model.*

/** Synthetic state and command handling; used only when EmulatorPreview.enabled. */
class EmulatorMedia {
    enum class Scenario(val title:String) {
        BLUETOOTH("Bluetooth music"), DISCONNECTED("No phone connected"), INCOMING("Incoming Bluetooth call"),
        CALL("Active Bluetooth call"), CARPLAY("CarPlay preview"), ANDROID_AUTO("Android Auto preview")
    }
    var scenario=Scenario.BLUETOOTH; private set
    var projectionConnected=false; private set
    var radio=radioDefaults(); private set
    var bluetooth=phoneDefaults(); private set
    private var track=0
    private val tracks=listOf(Triple("The Trees","Birch","Forreseted"),Triple("Night Drive","City Lights","After Hours"),Triple("Coast Road","Harbour","Sunday Morning"))
    fun scenario(next:Scenario) {
        scenario=next; projectionConnected=next in listOf(Scenario.CARPLAY,Scenario.ANDROID_AUTO)
        bluetooth=phoneDefaults().copy(phone=when(next) {
            Scenario.DISCONNECTED->PhoneState(phase=0)
            Scenario.INCOMING->PhoneState(phase=4,number="5550102040",hfp=1,muted=false)
            Scenario.CALL->PhoneState(phase=5,number="5550102040",elapsedMillis=83000,hfp=1,muted=false)
            else->PhoneState(phase=2,hfp=1,muted=false)
        },address=if(next==Scenario.DISCONNECTED)null else PHONE,
            name=if(next==Scenario.DISCONNECTED)"" else "Alex’s phone",
            values=bluetooth.values+(34 to if(next==Scenario.DISCONNECTED)0 else 2))
        metadata()
    }
    fun projection(connected:Boolean) { projectionConnected=connected }
    fun connectCall() { if(bluetooth.phone.phase==3) bluetooth=bluetooth.copy(phone=bluetooth.phone.copy(phase=5,elapsedMillis=0)) }
    fun tick() { if(bluetooth.phone.phase in listOf(5,7)) bluetooth=bluetooth.copy(phone=bluetooth.phone.copy(elapsedMillis=bluetooth.phone.elapsedMillis+1000)) }
    fun phone(action:PhoneAction) {
        if(bluetooth.phone.command(action)==null) return
        val p=bluetooth.phone
        bluetooth=bluetooth.copy(phone=when(action) {
            PhoneAction.ANSWER->p.copy(phase=5,elapsedMillis=0)
            PhoneAction.END->p.copy(phase=2,number=null,elapsedMillis=0,muted=false)
            PhoneAction.AUDIO->p.copy(hfp=if(p.hfp==1)0 else 1)
            PhoneAction.MUTE->p.copy(muted=p.muted!=true)
        })
    }
    private fun metadata() {
        val t=tracks[Math.floorMod(track,tracks.size)]
        bluetooth=bluetooth.copy(title=t.first,artist=t.second,album=t.third)
    }
    fun bt(command:Int,values:IntArray=intArrayOf(),text:String?=null) {
        val v=values.firstOrNull() ?: 0
        when(command) {
            0,1->{ track+=if(command==0)-1 else 1; metadata() }
            3,27->bluetooth=bluetooth.copy(values=bluetooth.values+(13 to if(command==3)0 else 1))
            9->phone(PhoneAction.ANSWER)
            10->phone(PhoneAction.END)
            14->phone(PhoneAction.AUDIO)
            42->phone(PhoneAction.MUTE)
            13->bluetooth=bluetooth.copy(address=null,name="",phone=PhoneState(phase=0),values=bluetooth.values+(34 to 0)+(13 to 0))
            31->bluetooth=bluetooth.copy(values=bluetooth.values+(34 to if(v==0)0 else 2))
            20->bluetooth=bluetooth.copy(discovering=v!=0,devices=if(v==0)bluetooth.devices else bluetooth.devices+(DISCOVERED to BtDevice(DISCOVERED,"Sam’s phone",false)))
            7->if(text!=null) bluetooth=bluetooth.copy(phone=PhoneState(phase=3,number=text,hfp=1,muted=false))
            24->if(text!=null) {
                val d=bluetooth.devices[text] ?: return
                bluetooth=bluetooth.copy(address=text,name=d.name,phone=PhoneState(phase=2,hfp=1,muted=false),devices=bluetooth.devices+(text to d.copy(paired=true)),values=bluetooth.values+(34 to 2))
                metadata()
            }
            40->if(text!=null) { bluetooth=bluetooth.copy(devices=bluetooth.devices-text); if(bluetooth.address==text) bt(13) }
            18->if(text!=null) bluetooth=bluetooth.copy(pin=text)
            19->if(text!=null) bluetooth=bluetooth.copy(localName=text)
            23->bluetooth=bluetooth.copy(values=bluetooth.values+(32 to (text?.toIntOrNull() ?: v)))
            28->bluetooth=bluetooth.copy(values=bluetooth.values+(20 to if(v>0)5 else 0))
            30->bluetooth=bluetooth.copy(values=bluetooth.values+(33 to v))
        }
    }
    fun sync(history:Boolean) { bluetooth=bluetooth.copy(syncMessage=if(history) "Call history synced" else "Contacts synced",contacts=contacts(),recents=recents()) }
    fun radio(command:Int,values:IntArray) {
        val v=values.firstOrNull() ?: 0
        val callback=mapOf(12 to 2,14 to if(v==0)17 else 18,15 to 19,16 to 15,17 to 21,18 to 23,19 to 9,20 to 6,21 to 5)[command]
        if(callback!=null) {
            val requested=values.getOrElse(1){v}
            val setting=if(command==14) when(requested) { -1->(radio.values[callback] ?: 0)+1; -2->(radio.values[callback] ?: 0)-1; else->requested }.coerceIn(0,100) else v
            radio=radio.copy(values=radio.values+(callback to setting)); return
        }
        fun tune(f:Int) {
            val lo=radio.minimum!!; val hi=radio.maximum!!
            val next=if(f>hi)lo else if(f<lo)hi else f
            radio=radio.copy(values=(radio.values-3)+(1 to next),station=if(radio.fm==true)"CROWN FM" else "AM RADIO",text="Music for the road")
        }
        when(command) {
            3,4,5,6,22->tune(radio.frequency!!+radio.step!!*(if(command in listOf(4,6))-1 else 1)*(if(command in listOf(5,6,22))10 else 1))
            7->radio.presets[v]?.let { tune(it); radio=radio.copy(values=radio.values+(3 to v)) }
            8->radio=radio.copy(presets=radio.presets+(v to radio.frequency!!),values=radio.values+(3 to v))
            9->{ radio=radio.copy(values=radio.values+(20 to if(radio.values[20]==1)0 else 1)); tune(radio.frequency!!+radio.step!!*10) }
            10->{ val base=radio.presetOffset!!; radio=radio.copy(presets=radio.presets+(0..5).associate { base+it to radio.minimum!!+it*radio.step!!*25 }) }
            11->{ val fm=v>=65536; radio=radio.copy(values=(radio.values-3)+(0 to v)+(1 to if(fm)10110 else 810),minimum=if(fm)8750 else 530,maximum=if(fm)10800 else 1710,step=if(fm)10 else 10); tune(radio.frequency!!) }
            13->values.getOrNull(1)?.let(::tune)
        }
    }
    companion object {
        const val PHONE="02:00:00:00:00:01"
        const val SECOND="02:00:00:00:00:02"
        const val DISCOVERED="02:00:00:00:00:03"
        private fun contacts()=listOf(Contact("Alex Morgan","5550102040"),Contact("Chris Taylor","5550103010"),Contact("Jamie Chen","5550104020"),Contact("Morgan Lee","5550105030"),Contact("Sam Rivera","5550106040"),Contact("Taylor Park","5550107050"),Contact("Workshop","5550108060"))
        private fun recents()=listOf(RecentCall(4,"Alex Morgan","5550102040","09 Oct 10:42"),RecentCall(5,"Jamie Chen","5550104020","09 Oct 09:15"),RecentCall(6,"Workshop","5550108060","08 Oct 17:20"))
        private fun phoneDefaults()=BluetoothState(connected=true,phone=PhoneState(phase=2,hfp=1,muted=false),address=PHONE,name="Alex’s phone",title="The Trees",artist="Birch",album="Forreseted",values=mapOf(13 to 1,20 to 0,32 to 0,33 to 5,34 to 2,44 to 4,45 to 3),localName="Crown",localAddress="02:00:00:00:01:00",pin="0000",devices=mapOf(PHONE to BtDevice(PHONE,"Alex’s phone",true),SECOND to BtDevice(SECOND,"Jamie’s phone",true)),contacts=contacts(),recents=recents())
        private fun radioDefaults()=RadioState(connected=true,values=mapOf(0 to 65536,1 to 10110,2 to 0,3 to 65539,5 to 10,6 to 1,9 to 0,15 to 1,17 to 22,18 to 18,19 to 18,20 to 0,21 to 1,22 to 0,23 to 0,29 to 1),presets=(0..17).associate { 65536+it to listOf(8900,9350,9750,10110,10400,10790)[it%6] }+(0..11).associate { it to 600+(it%6)*100 },station="CROWN FM",text="Music for the road",minimum=8750,maximum=10800,step=10)
    }
}
