package dev.crown.headunit.media

import android.content.*
import android.app.PendingIntent
import android.hardware.usb.UsbManager
import android.os.*
import dev.crown.headunit.model.*
import dev.crown.headunit.EmulatorPreview
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Process-wide hardware state, independent of any page or overlay permission. */
class MediaRepository private constructor(private val context:Context) {
    private val main=Handler(Looper.getMainLooper())
    private val prefs=context.getSharedPreferences("media",Context.MODE_PRIVATE)
    val policy=AudioPolicy(prefs.getString("source",null)?.let { runCatching { AudioSource.valueOf(it) }.getOrNull() })
    var radio=RadioState(); private set
    var bluetooth=BluetoothState(); private set
    private var started=false
    private val preview=if(EmulatorPreview.enabled) EmulatorMedia() else null
    val previewScenario get()=preview?.scenario
    val projectionConnected get()=preview?.projectionConnected ?: (dev.crown.headunit.projection.ProjectionService.instance?.nativeState==4)
    fun previewScenario(scenario:EmulatorMedia.Scenario) {
        val mock=preview ?: return
        mock.scenario(scenario); sessionMode=if(mock.projectionConnected)PhoneMode.CARPLAY else if(scenario==EmulatorMedia.Scenario.DISCONNECTED)null else PhoneMode.BLUETOOTH
        policy.call(false); policy.select(if(mock.projectionConnected)AudioSource.CARPLAY else AudioSource.BLUETOOTH)
        publishPreview()
    }
    private fun publishPreview() {
        val mock=preview ?: return
        radio=mock.radio; bluetooth=mock.bluetooth
        policy.call(bluetooth.phone.active); notifyChanged(); notifyPhone()
    }
    private val previewTick=object:Runnable {
        override fun run() {
            val mock=preview ?: return
            val changing=mock.bluetooth.phone.phase in listOf(5,7) || mock.radio.values[20]==1
            if(changing) {
                mock.tick()
                if(mock.radio.values[20]==1) mock.radio(5,intArrayOf())
                publishPreview()
            }
            main.postDelayed(this,1000)
        }
    }

    private val observers=mutableSetOf<()->Unit>()
    private val phoneObservers=mutableSetOf<(PhoneState)->Unit>()
    private var popupOwners=0
    private var projectionCalling=false
    private var associateOnPermission:String?=null
    private var pendingPhoneChoice=false
    private var sessionMode:PhoneMode?=null
    private var sessionUsb:String?=null
    private var permissionSession:String?=null
    private var contactSync=false
    private var historySync=false
    private var historyStage=0
    private var syncAddress:String?=null
    private var wasLoading=false
    private var contactsBuffer=mutableListOf<Contact>()
    private var historyBuffer=mutableListOf<RecentCall>()
    private val timeout=Runnable { finishSync("Sync did not complete. Allow contacts and call history sharing on your phone, then retry.") }
    private val system:FytModule=FytModule(context,0,listOf(0),{ _,ints,_->
        val actual=AudioSource.entries.firstOrNull { it.fytId==ints?.firstOrNull() }
        if(actual!=null && !policy.calling && actual!=policy.selected) {
            if(policy.selected==AudioSource.RADIO) { systemCommand(0,1); if(actual==AudioSource.BLUETOOTH) btCommand(3) }
            else if(policy.selected==null) { policy.select(actual); notifyChanged() }
        }
    },{ connected ->
        if(connected) {
            // Crown owns USB projection; prevent the stock auto-connect path taking over Bluetooth.
            systemCommand(166,0)
            policy.selected?.let { systemCommand(0,it.fytId) }
        }
    })
    private val nativeRadio=NativeRadioController(context,{ policy.selected==AudioSource.RADIO && !policy.calling },{ state ->
        radio=state.copy(connected=radio.connected); notifyChanged()
    },{ command,values -> tuner.send(command,values) })
    private val tuner:FytModule=FytModule(context,1,(0..29).toList(),{ code,ints,strings ->
        if(nativeRadio.available) nativeRadio.feedback(code,ints,strings) else radio=radio.apply(code,ints,strings)
        notifyChanged()
    },{ ready ->
        radio=if(ready) radio.copy(connected=true) else radio.copy(connected=false); notifyChanged()
        if(ready && policy.selected==AudioSource.RADIO) nativeRadio.start(radio)
    })
    private val bt:FytModule=FytModule(context,2,listOf(0,1,2,5,6,7,8,9,12,13,14,15,16,18,20,21,22,24,25,26,28,29,31,32,33,34,35,42,44,45),::receiveBluetooth,{ ready ->
        bluetooth=if(ready) bluetooth.copy(connected=true) else BluetoothState()
        if(!ready) finishSync("Bluetooth disconnected")
        notifyChanged(); notifyPhone()
    })
    fun start() {
        if(started) return; started=true
        if(preview!=null) { publishPreview(); main.postDelayed(previewTick,1000); return }
        val receiver=object:BroadcastReceiver() {
            override fun onReceive(context:Context,intent:Intent) {
                if(intent.action=="dev.crown.headunit.USB_IDENTITY") {
                    if(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false) && permissionSession==usbSession()) {
                        val usb=usbIdentity(); val mode=sessionMode
                        if(usb!=null && mode!=null) {
                            prefs.edit().putString("mode:$usb",mode.name).apply()
                            associateOnPermission?.let { prefs.edit().putString("associate:$usb",it).putString("mode:$it",mode.name).apply() }
                        }
                    }
                    associateOnPermission=null; notifyChanged()
                }
            }
        }
        if(Build.VERSION.SDK_INT>=33) context.registerReceiver(receiver,IntentFilter("dev.crown.headunit.USB_IDENTITY"),Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") context.registerReceiver(receiver,IntentFilter("dev.crown.headunit.USB_IDENTITY"))
        system.start(); tuner.start(); bt.start()

    }
    fun observe(observer:()->Unit) { observers.add(observer); observer() }
    fun unobserve(observer:()->Unit) { observers.remove(observer) }
    private fun notifyChanged() { observers.toList().forEach { it() } }
    private fun notifyPhone() { phoneObservers.toList().forEach { it(bluetooth.phone) } }
    fun observePhone(observer:(PhoneState)->Unit) { phoneObservers.add(observer); observer(bluetooth.phone) }
    fun unobservePhone(observer:(PhoneState)->Unit) { phoneObservers.remove(observer) }
    fun acquirePopup() { popupOwners++; suppressStock(true) }
    fun releasePopup() { popupOwners=(popupOwners-1).coerceAtLeast(0); if(popupOwners==0) suppressStock(false) }
    private fun suppressStock(own:Boolean) {
        if(preview!=null) return
        context.sendBroadcast(Intent("com.android.ecar.send").setPackage("com.syu.ms").putExtra("ecarSendKey",if(own) "BluetoothMakeCall" else "HideCallUI"))
    }
    private fun receiveBluetooth(code:Int,ints:IntArray?,strings:Array<String>?) {
        val oldAddress=bluetooth.address
        bluetooth=bluetooth.apply(code,ints,strings)
        if(code==6 && bluetooth.address!=oldAddress) {
            finishSync("")
            bluetooth=bluetooth.copy(contacts=emptyList(),recents=emptyList(),title="",artist="",album="",syncMessage="",values=bluetooth.values-44-45)
            loadCache()
        }
        if(code==9) {
            if(bluetooth.phone.active) nativeRadio.leave()
            policy.call(bluetooth.phone.active || projectionCalling)?.let { systemCommand(0,it.fytId) }
            if(popupOwners>0) suppressStock(true)
            if(bluetooth.phone.phase==0) finishSync("Phone disconnected")
        }
        if(code==22 && contactSync && syncAddress==bluetooth.address && strings!=null && strings.size>=2) {
            val number=strings[1].filter { it.isDigit() || it=='+' }.take(64)
            if(number.isNotBlank()) {
                val contact=Contact(strings[0].ifBlank { number }.take(256),number)
                if(contact !in contactsBuffer) contactsBuffer.add(contact)
                bluetooth=bluetooth.copy(syncMessage="Syncing contacts (${contactsBuffer.size})")
            }
        }
        if(code==35 && historySync && syncAddress==bluetooth.address && strings!=null && strings.size>=3 && ints?.firstOrNull() in 4..6) {
            val record=RecentCall(ints!![0],strings[0].take(256),strings[1].take(64),strings[2].take(64))
            if(record !in historyBuffer) historyBuffer.add(record)
        }
        if(code==29 && (contactSync || historySync)) {
            val loading=ints?.firstOrNull() in listOf(2,4)
            if(loading) wasLoading=true
            else if(wasLoading) {
                wasLoading=false
                if(contactSync) {
                    bluetooth=bluetooth.copy(contacts=contactsBuffer.sortedBy { it.name.lowercase(Locale.ROOT) })
                    saveCache(); finishSync(if(contactsBuffer.isEmpty()) "No contacts received. Check sharing permission on your phone." else "Contacts synced")
                } else if(historyStage<2) { historyStage++; btCommand(35+historyStage) }
                else {
                    bluetooth=bluetooth.copy(recents=historyBuffer.toList()); saveCache()
                    finishSync(if(historyBuffer.isEmpty()) "No call history received. Check sharing permission on your phone." else "Call history synced")
                }
            }
        }
        notifyChanged(); notifyPhone()
    }
    fun projectionCall(active:Boolean) {
        projectionCalling=active
        if(active) nativeRadio.leave()
        policy.call(active || bluetooth.phone.active)?.let { systemCommand(0,it.fytId) }
        notifyChanged()
    }
    fun select(source:AudioSource):Boolean {
        if(!policy.select(source)) return false
        prefs.edit().putString("source",source.name).apply()
        if(preview!=null) {
            if(source!=AudioSource.BLUETOOTH) preview.bt(3)
            publishPreview(); return true
        }
        if(source!=AudioSource.CARPLAY) dev.crown.headunit.projection.ProjectionService.instance?.relinquishAudio()
        if(source!=AudioSource.BLUETOOTH) btCommand(3)
        systemCommand(0,source.fytId)
        if(source==AudioSource.RADIO) nativeRadio.start(radio) else nativeRadio.leave()
        notifyChanged(); return true
    }
    fun systemCommand(command:Int,vararg values:Int) { if(preview==null) system.send(command,values) }
    fun radioCommand(command:Int,vararg values:Int) {
        if(!radio.connected || policy.calling) return
        if(preview!=null) { preview.radio(command,values); publishPreview(); return }
        if(!nativeRadio.command(command,values)) tuner.send(command,values)
    }
    fun btCommand(command:Int,vararg values:Int) { if(preview!=null) { preview.bt(command,values); publishPreview() } else if(bluetooth.connected) bt.send(command,values) }
    fun btText(command:Int,text:String) {
        if(preview!=null) {
            preview.bt(command,text=text); publishPreview()
            if(command==7) main.postDelayed({ if(bluetooth.phone.phase==3) { preview.connectCall(); publishPreview() } },1200)
        } else if(bluetooth.connected) bt.send(command,strings=arrayOf(text))
    }
    fun phoneAction(action:PhoneAction) { if(preview!=null) { preview.phone(action); publishPreview() } else bluetooth.phone.command(action)?.let { bt.send(it.command,it.values) } }
    fun discover() {
        bluetooth=bluetooth.copy(discovering=true,devices=bluetooth.devices.filterValues { it.paired }); btCommand(20,1); notifyChanged()
    }
    fun queryDevices() { btCommand(5,0) }
    fun forget(address:String) {
        btText(40,address)
        prefs.edit().remove("mode:$address").remove("cache:$address").apply()
        prefs.all.filter { it.key.startsWith("associate:") && it.value==address }.keys.forEach { prefs.edit().remove(it).apply() }
        bluetooth=bluetooth.copy(devices=bluetooth.devices-address)
        if(bluetooth.address==address) { finishSync(""); bluetooth=bluetooth.copy(contacts=emptyList(),recents=emptyList()) }
        notifyChanged()
    }
    val syncing get()=contactSync || historySync
    fun syncContacts():Boolean=beginSync(true)
    fun syncHistory():Boolean=beginSync(false)
    private fun beginSync(contacts:Boolean):Boolean {
        if(!bluetooth.linked || bluetooth.address==null || contactSync || historySync) return false
        if(preview!=null) {
            contactSync=contacts; historySync=!contacts
            bluetooth=bluetooth.copy(syncMessage=if(contacts)"Syncing contacts…" else "Syncing call history…"); notifyChanged()
            main.postDelayed({ preview.sync(!contacts); contactSync=false; historySync=false; publishPreview() },900)
            return true
        }
        contactSync=contacts; historySync=!contacts; syncAddress=bluetooth.address; wasLoading=false; historyStage=0
        contactsBuffer.clear(); historyBuffer.clear()
        bluetooth=bluetooth.copy(syncMessage=if(contacts) "Syncing contacts; allow sharing on your phone" else "Syncing call history; allow sharing on your phone")
        main.removeCallbacks(timeout); main.postDelayed(timeout,60000)
        btCommand(if(contacts)26 else 35); notifyChanged(); return true
    }
    private fun finishSync(message:String) {
        contactSync=false; historySync=false; syncAddress=null; wasLoading=false; main.removeCallbacks(timeout)
        bluetooth=bluetooth.copy(syncMessage=message)
        notifyChanged()
    }
    private fun saveCache() {
        val address=bluetooth.address ?: return
        val contacts=JSONArray(); bluetooth.contacts.forEach { contacts.put(JSONArray(listOf(it.name,it.number))) }
        val recents=JSONArray(); bluetooth.recents.forEach { recents.put(JSONArray(listOf(it.type,it.name,it.number,it.date))) }
        prefs.edit().putString("cache:$address",JSONObject().put("contacts",contacts).put("recents",recents).toString()).apply()
    }
    private fun loadCache() {
        val address=bluetooth.address ?: return
        runCatching {
            val json=JSONObject(prefs.getString("cache:$address",null) ?: return)
            val c=json.getJSONArray("contacts"); val r=json.getJSONArray("recents")
            bluetooth=bluetooth.copy(contacts=(0 until c.length()).map { val a=c.getJSONArray(it); Contact(a.getString(0),a.getString(1)) },
                recents=(0 until r.length()).map { val a=r.getJSONArray(it); RecentCall(a.getInt(0),a.getString(1),a.getString(2),a.getString(3)) })
        }
    }
    /** Serial access may need Android USB permission. An unknown phone is session-only. */
    fun usbIdentity():String? {
        val devices=context.getSystemService(UsbManager::class.java).deviceList.values.filter { it.vendorId==0x05ac }
        if(devices.size!=1) return null
        return runCatching { devices.single().serialNumber?.takeIf { it.isNotBlank() }?.let { "usb:$it" } }.getOrNull()
    }
    private fun usbSession():String?=context.getSystemService(UsbManager::class.java).deviceList.values.singleOrNull { it.vendorId==0x05ac }?.let { "${it.deviceName}:${it.deviceId}" }
    private fun requestUsbIdentity() {
        val manager=context.getSystemService(UsbManager::class.java)
        val device=manager.deviceList.values.singleOrNull { it.vendorId==0x05ac } ?: return
        if(!manager.hasPermission(device) && permissionSession!=usbSession()) {
            permissionSession=usbSession()
            val permission=PendingIntent.getBroadcast(context,23,Intent("dev.crown.headunit.USB_IDENTITY").setPackage(context.packageName),PendingIntent.FLAG_UPDATE_CURRENT or (if(Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else 0))
            runCatching { manager.requestPermission(device,permission) }
        }
    }
    @Synchronized fun chosenMode():PhoneMode? {
        if(preview!=null) return sessionMode ?: if(bluetooth.linked)PhoneMode.BLUETOOTH else null
        val usb=usbIdentity(); val session=usbSession()
        if(session!=sessionUsb) {
            if(pendingPhoneChoice && session!=null) {
                pendingPhoneChoice=false; sessionUsb=session
                if(usb!=null && sessionMode!=null) prefs.edit().putString("mode:$usb",sessionMode!!.name).apply()
            } else { sessionMode=null; sessionUsb=session; pendingPhoneChoice=false }
        }
        if(usb==null && session!=null && (sessionMode!=null || prefs.all.keys.any { it.startsWith("mode:usb:") })) main.post { requestUsbIdentity() }
        if(sessionMode!=null) return sessionMode
        if(usb!=null) {
            val address=prefs.getString("associate:$usb",null)
            return (address?.let { prefs.getString("mode:$it",null) } ?: prefs.getString("mode:$usb",null))?.let { runCatching { PhoneMode.valueOf(it) }.getOrNull() }
        }
        return bluetooth.address?.let { prefs.getString("mode:$it",null) }?.let { runCatching { PhoneMode.valueOf(it) }.getOrNull() }
    }
    @Synchronized fun choosePhone(mode:PhoneMode,associateBluetooth:Boolean=false):Boolean {
        if(policy.calling) return false
        if(preview!=null) {
            sessionMode=mode
            if(mode==PhoneMode.CARPLAY) preview.scenario(if(preview.scenario==EmulatorMedia.Scenario.ANDROID_AUTO)EmulatorMedia.Scenario.ANDROID_AUTO else EmulatorMedia.Scenario.CARPLAY)
            else preview.projection(false)
            val selected=select(if(mode==PhoneMode.CARPLAY)AudioSource.CARPLAY else AudioSource.BLUETOOTH)
            publishPreview(); return selected
        }
        sessionUsb=usbSession(); sessionMode=mode; pendingPhoneChoice=sessionUsb==null
        val usb=usbIdentity(); val address=bluetooth.address
        val key=if(mode==PhoneMode.BLUETOOTH) address else usb ?: address
        if(key!=null) prefs.edit().putString("mode:$key",mode.name).apply()
        if(associateBluetooth && address!=null && usb!=null) prefs.edit().putString("associate:$usb",address).putString("mode:$address",mode.name).apply()
        // The current USB phone also remembers an explicit BT choice, preventing USB takeover.
        if(mode==PhoneMode.BLUETOOTH && usb!=null) prefs.edit().putString("mode:$usb",mode.name).apply()
        associateOnPermission=if(associateBluetooth) address else null
        requestUsbIdentity()
        val selected=select(if(mode==PhoneMode.CARPLAY) AudioSource.CARPLAY else AudioSource.BLUETOOTH)
        if(mode==PhoneMode.BLUETOOTH) dev.crown.headunit.projection.ProjectionService.instance?.stopSession()
        else dev.crown.headunit.projection.ProjectionService.start(context)
        return selected
    }
    fun mayStartProjection()=chosenMode()==PhoneMode.CARPLAY && !policy.calling
    fun projectionSelected()=policy.projectionMayTakeAudio() && chosenMode()==PhoneMode.CARPLAY
    fun phoneLabel():String=when {
        preview?.projectionConnected==true -> if(preview.scenario==EmulatorMedia.Scenario.ANDROID_AUTO)"Android Auto" else "CarPlay"
        dev.crown.headunit.projection.ProjectionService.instance?.nativeState==4 && chosenMode()==PhoneMode.CARPLAY -> "CarPlay"
        bluetooth.musicConnected || bluetooth.linked -> "Bluetooth audio"
        else -> "Link Phone"
    }
    companion object {
        @Volatile private var instance:MediaRepository?=null
        fun get(context:Context):MediaRepository=instance ?: synchronized(this) { instance ?: MediaRepository(context.applicationContext).also { instance=it; it.start() } }
    }
}
