package dev.crown.headunit.media

import android.content.*
import android.app.PendingIntent
import android.hardware.usb.UsbManager
import android.os.*
import dev.crown.headunit.model.*
import dev.crown.headunit.EmulatorPreview
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors

/** Synced contacts and call history, one JSON file per phone, kept apart from the frequently written `media` preferences. */
internal class PhoneCacheFiles(private val directory:File) {
    fun file(address:String)=File(directory,address.map { if(it.isLetterOrDigit()) it else '_' }.joinToString("")+".json")
    fun read(address:String):String?=file(address).takeIf { it.isFile }?.readText()
    fun write(address:String,json:String) {
        directory.mkdirs()
        val target=file(address); val temp=File(directory,"${target.name}.tmp")
        FileOutputStream(temp).use { it.write(json.toByteArray()); it.fd.sync() }
        if(!temp.renameTo(target)) { temp.delete(); throw IOException("Could not replace ${target.name}") }
    }
    fun remove(address:String) { file(address).delete() }
    /** Copies legacy `cache:<address>` preference values into files and returns the keys to remove. A failed copy keeps its key for the next start; an existing file is newer and wins. */
    fun migrate(legacy:Map<String,*>):List<String> = legacy.mapNotNull { (key,value) ->
        val address=key.removePrefix("cache:")
        when {
            !key.startsWith("cache:") -> null
            value !is String || address.isEmpty() || file(address).exists() -> key
            else -> runCatching { write(address,value); key }.getOrNull()
        }
    }
}

/** Process-wide hardware state, independent of any page or overlay permission. */
class MediaRepository private constructor(private val context:Context) {
    private val main=Handler(Looper.getMainLooper())
    private val prefs=context.getSharedPreferences("media",Context.MODE_PRIVATE)
    val policy=AudioPolicy(prefs.getString("source",null)?.let { runCatching { AudioSource.valueOf(it) }.getOrNull() })
    var radio=RadioState(); private set
    @Volatile var bluetooth=BluetoothState(); private set
    private val powerTransition=BluetoothPowerTransition()
    @Volatile private var powerWriteGeneration=0L
    @Volatile var bluetoothPowerRevision=0L; private set
    val requestedBluetoothPower get()=powerTransition.requested
    val bluetoothPowerUnconfirmed get()=powerTransition.unconfirmed
    private val powerTimeout=Runnable { powerWriteGeneration++; powerTransition.expire(); notifyChanged() }
    private var started=false
    private val preview=if(EmulatorPreview.enabled) EmulatorMedia() else null
    private var previewFrozen=false
    private var previewPowerEcho=true
    fun previewPowerFeedback(enabled:Boolean) { if(preview!=null)previewPowerEcho=enabled }
    private val contactBooks=mutableMapOf<String,PhoneContactBook>()
    private val automaticSync=AutomaticContactSync()
    private var previewSync:Runnable?=null
    private var syncGeneration=0L
    private val cacheWorker=Executors.newSingleThreadExecutor()
    private val cacheFiles by lazy { PhoneCacheFiles(File(context.filesDir,"contact-cache")) }
    /** Main thread only. A cache load posts its result only if no newer load, save or forget happened since. */
    private var cacheGeneration=0L
    /** Phone whose cached contacts are still being read; automatic and manual sync wait for it. */
    private var cacheLoading:String?=null
    fun freezePreviewUpdates(frozen:Boolean) { if(preview!=null)previewFrozen=frozen }
    fun previewBluetoothFeedback(code:Int,ints:IntArray?=null,strings:Array<String>?=null) {
        val mock=preview ?: return
        mock.feedback(code,ints,strings); publishPreview()
    }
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
        if(bluetooth.address!=mock.bluetooth.address || !mock.bluetooth.linked)finishSync("")
        val previous=bluetooth
        radio=mock.radio; bluetooth=mock.bluetooth
        observeBluetoothPower(previous)
        policy.call(bluetooth.phone.active); notifyChanged(); notifyPhone(); maybeAutomaticSync()
    }
    fun previewRadioFailure() {
        if(preview==null)return
        radio=radio.copy(nativeReady=false,issue="Radio open unavailable. Select Radio again to retry; check factory radio setup.")
        notifyChanged()
    }
    private val previewTick=object:Runnable {
        override fun run() {
            val mock=preview ?: return
            val changing=mock.bluetooth.phone.phase in listOf(5,7) || mock.radio.values[20]==1
            if(changing && !previewFrozen) {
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
    private var sessionBluetooth:String?=null
    private var permissionSession:String?=null
    @Volatile private var contactSync=false
    @Volatile private var historySync=false
    private var historyStage=0
    private var syncAddress:String?=null
    private var wasLoading=false
    private val contactsBuffer=BoundedTransfer<Contact>(10000)
    private val historyBuffer=BoundedTransfer<RecentCall>(5000)
    private val timeout=Runnable { finishSync("Sync did not complete. Allow contacts and call history sharing on your phone, then retry.") }
    private var syncStarted=0L
    private var syncDeadline=0L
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
        if(nativeRadio.handlesCommands) nativeRadio.feedback(code,ints,strings) else radio=radio.apply(code,ints,strings)
        notifyChanged()
    },{ ready ->
        radio=if(ready) radio.copy(connected=true) else radio.copy(connected=false); notifyChanged()
        if(!ready)nativeRadio.leave()
        if(ready && policy.selected==AudioSource.RADIO) nativeRadio.start(radio)
    })
    private val bt:FytModule=FytModule(context,2,listOf(6,9,0,1,2,5,7,8,12,13,14,15,16,18,20,21,22,24,25,26,28,29,31,32,33,34,35,42,43,44,45,47,51),::receiveBluetooth,{ ready ->
        val previous=bluetooth; bluetoothPowerRevision++
        bluetooth=if(ready) bluetooth.copy(connected=true) else BluetoothState()
        observeBluetoothPower(previous)
        if(!ready) finishSync("Bluetooth disconnected")
        notifyChanged(); notifyPhone(); maybeAutomaticSync()
    })
    fun start() {
        if(started) return; started=true
        cacheWorker.execute(::migrateCache)
        if(preview!=null) { publishPreview(); main.postDelayed(previewTick,1000); return }
        val receiver=object:BroadcastReceiver() {
            override fun onReceive(context:Context,intent:Intent) {
                if(intent.action=="dev.crown.headunit.USB_IDENTITY") {
                    val usbNow=refreshUsb()
                    if(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false) && permissionSession==usbNow.session) {
                        val usb=usbNow.identity; val mode=sessionMode; val associate=associateOnPermission
                        if(usb!=null && mode!=null) saveChoice {
                            putString("mode:$usb",mode.name)
                            if(associate!=null) { putString("associate:$usb",associate); putString("mode:$associate",mode.name) }
                        }
                    }
                    associateOnPermission=null; notifyChanged()
                    dev.crown.headunit.projection.ProjectionService.instance?.usbPermissionResult(intent)
                }
            }
        }
        // Below API 33 the receiver requires Crown's signature permission; the USB PendingIntent is sent with Crown's identity.
        if(Build.VERSION.SDK_INT>=33) context.registerReceiver(receiver,IntentFilter("dev.crown.headunit.USB_IDENTITY"),Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") context.registerReceiver(receiver,IntentFilter("dev.crown.headunit.USB_IDENTITY"),INTERNAL_PERMISSION,null)
        val usbReceiver=object:BroadcastReceiver() {
            override fun onReceive(context:Context,intent:Intent) { usbChanged(); notifyChanged() }
        }
        // Priority 1 delivers this before ProjectionService's priority-0 receiver for the same broadcast,
        // so the chosenMode() it calls there already sees the new device list.
        val usbFilter=IntentFilter().apply { addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED); priority=1 }
        if(Build.VERSION.SDK_INT>=33) context.registerReceiver(usbReceiver,usbFilter,Context.RECEIVER_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") context.registerReceiver(usbReceiver,usbFilter)
        system.start(); tuner.start(); bt.start()

    }
    fun observe(observer:()->Unit) { observers.add(observer); observer() }
    fun unobserve(observer:()->Unit) { observers.remove(observer) }
    @Volatile private var changePending=false
    private val dispatchChange=Runnable { changePending=false; observers.toList().forEach { it() } }
    /** Changes raised before the main loop's next turn reach observers in one pass. */
    private fun notifyChanged() { if(changePending)return; changePending=true; main.post(dispatchChange) }
    private class CallerNames(val number:String?,val otherNumber:String?,val contacts:List<Contact>,val name:String?,val otherName:String?)
    @Volatile private var callerMemo:CallerNames?=null
    private var publishedPhone:PhoneState?=null
    /**
     * Caller names resolve against up to 10,000 contacts, so names are reused until a call number or the contact list
     * changes. Every other field, such as the per-second elapsedMillis, comes from the current call state.
     */
    fun phoneDisplay():PhoneState {
        val s=bluetooth; val phone=s.phone
        val memo=callerMemo?.takeIf { it.number==phone.number && it.otherNumber==phone.otherNumber && it.contacts===s.contacts }
            ?: phone.resolveCallers(s.contacts.map { it.name to it.number }).let {
                CallerNames(phone.number,phone.otherNumber,s.contacts,it.callerName,it.otherCallerName).also { names -> callerMemo=names }
            }
        return phone.copy(callerName=memo.name,otherCallerName=memo.otherName)
    }
    private fun notifyPhone() {
        val display=phoneDisplay()
        if(display==publishedPhone)return
        publishedPhone=display; phoneObservers.toList().forEach { it(display) }
    }
    fun observePhone(observer:(PhoneState)->Unit) { phoneObservers.add(observer); observer(phoneDisplay()) }
    fun unobservePhone(observer:(PhoneState)->Unit) { phoneObservers.remove(observer) }
    fun acquirePopup() { popupOwners++; suppressStock(true) }
    fun releasePopup() { popupOwners=(popupOwners-1).coerceAtLeast(0); if(popupOwners==0) suppressStock(false) }
    private fun suppressStock(own:Boolean) {
        if(preview!=null) return
        context.sendBroadcast(Intent("com.android.ecar.send").setPackage("com.syu.ms").putExtra("ecarSendKey",if(own) "BluetoothMakeCall" else "HideCallUI"))
    }
    private fun receiveBluetooth(code:Int,ints:IntArray?,strings:Array<String>?) {
        val previous=bluetooth
        val oldAddress=bluetooth.address
        bluetooth=bluetooth.apply(code,ints,strings)
        observeBluetoothPower(previous)
        if(code==6 && bluetooth.address!=oldAddress) {
            finishSync("")
            bluetooth=bluetooth.copy(contacts=emptyList(),recents=emptyList(),title="",artist="",album="",syncMessage="",values=bluetooth.values-44-45)
            if(oldAddress!=null)bluetooth=bluetooth.copy(phone=PhoneState(uncertainCall=policy.calling))
            loadCache()
        }
        if(code==9 || code==31 && bluetooth.powerOn==false) {
            if(bluetooth.phone.active) nativeRadio.leave()
            policy.call(bluetooth.phone.active || projectionCalling)?.let(::restoreSource)
            if(popupOwners>0) suppressStock(true)
            if(bluetooth.phone.phase==0) finishSync("Phone disconnected")
        }
        if(code==22 && contactSync && syncAddress==bluetooth.address && strings!=null && strings.size>=2) {
            val number=strings[1].filter { it.isDigit() || it=='+' }.take(64)
            if(number.isNotBlank()) {
                val contact=Contact(strings[0].ifBlank { number }.take(256),number)
                contactsBuffer.add(contact); extendSync()
                bluetooth=bluetooth.copy(syncMessage="Syncing contacts (${contactsBuffer.size})")
            }
        }
        if(code==35 && historySync && syncAddress==bluetooth.address && strings!=null && strings.size>=3 && ints?.firstOrNull() in 4..6) {
            val record=RecentCall(ints!![0],strings[0].take(256),strings[1].take(64),strings[2].take(64))
            historyBuffer.add(record); extendSync()
        }
        if(code==29 && (contactSync || historySync) && bluetooth.linked && syncAddress==bluetooth.address) {
            val loading=ints?.firstOrNull() in listOf(2,4)
            if(loading) wasLoading=true
            else if(wasLoading) {
                wasLoading=false
                if(contactSync) {
                    if(contactsBuffer.isNotEmpty())bluetooth=bluetooth.copy(contacts=contactsBuffer.sortedBy { it.name.lowercase(Locale.ROOT) })
                    reconcileContactBook()
                    saveCache(); finishSync(when { contactsBuffer.isEmpty()->"No contacts received. Check sharing permission on your phone; saved contacts kept."
                        contactsBuffer.overflowed->"Partial transfer: first 10,000 contacts saved"; else->"Contacts synced" })
                } else if(historyStage<2) { historyStage++; extendSync(); btCommand(35+historyStage) }
                else {
                    if(historyBuffer.isNotEmpty())bluetooth=bluetooth.copy(recents=historyBuffer.toList()); saveCache()
                    finishSync(when { historyBuffer.isEmpty()->"No call history received. Check sharing permission on your phone; saved history kept."
                        historyBuffer.overflowed->"Partial transfer: first 5,000 call records saved"; else->"Call history synced" })
                }
            }
        }
        notifyChanged(); notifyPhone(); maybeAutomaticSync()
    }
    fun projectionCall(active:Boolean) {
        if(projectionCalling==active)return
        projectionCalling=active
        if(active) nativeRadio.leave()
        policy.call(active || bluetooth.phone.active)?.let(::restoreSource)
        notifyChanged(); maybeAutomaticSync()
    }
    private fun restoreSource(source:AudioSource) {
        systemCommand(0,source.fytId)
        if(preview==null && source==AudioSource.RADIO)nativeRadio.start(radio)
    }
    val projectionUsingBluetooth get()=if(preview!=null)preview.projectionConnected else
        dev.crown.headunit.projection.ProjectionService.instance?.snapshot?.phase?.let {
            it !in listOf(dev.crown.headunit.projection.ProjectionPhase.IDLE,dev.crown.headunit.projection.ProjectionPhase.FAILED)
        } ?: false
    fun canChangeBluetoothPower()=requestedBluetoothPower==null && bluetooth.powerOn?.let {
        bluetooth.powerArguments(!it,policy.calling,projectionUsingBluetooth,syncing)!=null
    }==true
    fun changeBluetoothPower(enabled:Boolean,revision:Long):Boolean {
        if(revision!=bluetoothPowerRevision || requestedBluetoothPower!=null)return false
        val arguments=bluetooth.powerArguments(enabled,policy.calling,projectionUsingBluetooth,syncing) ?: return false
        val generation=++powerWriteGeneration
        powerTransition.request(enabled); main.removeCallbacks(powerTimeout); main.postDelayed(powerTimeout,8000)
        notifyChanged()
        if(preview!=null) { if(previewPowerEcho) { preview.bt(29,arguments); publishPreview() } }
        else bt.send(29,arguments,allowed={ generation==powerWriteGeneration && revision==bluetoothPowerRevision &&
            bluetooth.powerArguments(enabled,policy.calling,projectionUsingBluetooth,syncing)!=null })
        return true
    }
    private fun observeBluetoothPower(previous:BluetoothState) {
        val pending=requestedBluetoothPower!=null
        if(previous.address!=bluetooth.address || previous.powerOn!=bluetooth.powerOn || previous.connected!=bluetooth.connected) {
            bluetoothPowerRevision++
            if(previous.address!=bluetooth.address)powerTransition.cancel()
        }
        powerTransition.observe(bluetooth.connected,bluetooth.powerOn)
        if(pending && requestedBluetoothPower==null)powerWriteGeneration++
        if(requestedBluetoothPower==null)main.removeCallbacks(powerTimeout)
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
    fun systemCommand(command:Int,vararg values:Int,strings:Array<String>?=null) { if(preview==null) system.send(command,values,strings) }
    fun radioCommand(command:Int,vararg values:Int) {
        if(!radio.connected || policy.calling) return
        if(preview!=null) { preview.radio(command,values); publishPreview(); return }
        if(!nativeRadio.command(command,values)) tuner.send(command,values)
    }
    fun radioScanOrder()=nativeRadio.scanOrder()
    fun radioScanOrder(order:RadioScanOrder) { nativeRadio.scanOrder(order); notifyChanged() }
    fun btCommand(command:Int,vararg values:Int) { if(preview!=null) { preview.bt(command,values); publishPreview() } else if(bluetooth.connected) bt.send(command,values) }
    fun btText(command:Int,text:String) {
        if(preview!=null) {
            preview.bt(command,text=text); publishPreview()
            if(command==7) main.postDelayed({ if(bluetooth.phone.phase==3) { preview.connectCall(); publishPreview() } },1200)
        } else if(bluetooth.connected) bt.send(command,strings=arrayOf(text))
    }
    fun connectProjectionPhone(address:String,allowed:()->Boolean):Boolean {
        fun ready()=allowed() && !policy.calling && bluetooth.connected && bluetooth.powerOn==true &&
            bluetooth.devices.values.any {it.paired && it.address.equals(address,true)}
        if(preview!=null || !ready())return false
        bt.send(24,strings=arrayOf(address),allowed=::ready)
        return true
    }
    /** Bind the existing projection choice to the handed-over phone without selecting an audio source. */
    @Synchronized fun continueProjectionForPhone(address:String):Boolean {
        if(policy.calling || !bluetooth.linked || !bluetooth.address.equals(address,true))return false
        sessionBluetooth=bluetooth.address;sessionUsb=refreshUsb().session;sessionMode=PhoneMode.CARPLAY;pendingPhoneChoice=false
        saveChoice { putString("mode:$address",PhoneMode.CARPLAY.name) }
        return true
    }
    fun phoneAction(action:PhoneAction) { if(preview!=null) { preview.phone(action); publishPreview() } else bluetooth.phone.command(action)?.let { bt.send(it.command,it.values) } }
    fun dtmf(key:String) { bluetooth.phone.dtmf(key)?.let { btCommand(it.command,*it.values) } }
    fun discover() {
        bluetooth=bluetooth.copy(discovering=true,devices=bluetooth.devices.filterValues { it.paired }); btCommand(20,1); notifyChanged()
    }
    fun queryDevices() { btCommand(5,0) }
    fun forget(address:String) {
        btText(40,address)
        saveChoice {
            remove("mode:$address"); remove("cache:$address"); remove("contact-book:$address")
            prefs.all.filter { it.key.startsWith("associate:") && it.value==address }.keys.forEach { remove(it) }
        }
        if(cacheLoading==address) { cacheGeneration++; cacheLoading=null }
        cacheWorker.execute { cacheFiles.remove(address) }
        contactBooks.remove(address); automaticSync.forget(address)
        bluetooth=bluetooth.copy(devices=bluetooth.devices-address)
        if(bluetooth.address==address) { finishSync(""); bluetooth=bluetooth.copy(contacts=emptyList(),recents=emptyList()) }
        notifyChanged()
    }
    val syncing get()=contactSync || historySync
    fun syncContacts():Boolean=beginSync(true)
    fun syncHistory():Boolean=beginSync(false)
    private fun beginSync(contacts:Boolean):Boolean {
        if(!bluetooth.linked || bluetooth.address==null || cacheLoading==bluetooth.address || contactSync || historySync || policy.calling || requestedBluetoothPower!=null) return false
        val owner=bluetooth.address!!
        automaticSync.observe(owner,true)
        if(contacts)automaticSync.started(owner)
        val generation=++syncGeneration
        syncAddress=owner
        if(preview!=null) {
            contactSync=contacts; historySync=!contacts
            val message=if(contacts)"Syncing contacts…" else "Syncing call history…"
            preview.syncMessage(message); bluetooth=bluetooth.copy(syncMessage=message); notifyChanged()
            previewSync=Runnable {
                if(generation!=syncGeneration || bluetooth.address!=owner || !bluetooth.linked)return@Runnable
                preview.sync(!contacts); publishPreview(); reconcileContactBook(); saveCache()
                finishSync(if(contacts)"Contacts synced" else "Call history synced")
            }.also { main.postDelayed(it,900) }
            return true
        }
        contactSync=contacts; historySync=!contacts; syncAddress=bluetooth.address; wasLoading=false; historyStage=0
        contactsBuffer.clear(); historyBuffer.clear()
        bluetooth=bluetooth.copy(syncMessage=if(contacts) "Syncing contacts; allow sharing on your phone" else "Syncing call history; allow sharing on your phone")
        syncStarted=SystemClock.uptimeMillis(); syncDeadline=0L; extendSync()
        btCommand(if(contacts)26 else 35); notifyChanged(); return true
    }
    /** A sync gives up SYNC_IDLE_MS after it starts or after its latest entry, and SYNC_LIMIT_MS after it starts at the latest. */
    private fun extendSync() {
        val deadline=minOf(SystemClock.uptimeMillis()+SYNC_IDLE_MS,syncStarted+SYNC_LIMIT_MS)
        // Large phone books deliver thousands of entries; re-arm only when the deadline moves by a second or more.
        if(deadline-syncDeadline<1000)return
        syncDeadline=deadline; main.removeCallbacks(timeout); main.postAtTime(timeout,deadline)
    }
    private fun finishSync(message:String) {
        syncGeneration++; previewSync?.let { main.removeCallbacks(it) }; previewSync=null
        contactSync=false; historySync=false; syncAddress=null; wasLoading=false; main.removeCallbacks(timeout)
        preview?.syncMessage(message); bluetooth=bluetooth.copy(syncMessage=message)
        notifyChanged()
    }
    fun contactBook(address:String?=bluetooth.address):PhoneContactBook {
        if(address==null)return PhoneContactBook()
        return contactBooks.getOrPut(address) {
            runCatching {
                val raw=prefs.getString("contact-book:$address",null)?.takeIf { it.length<=100000 } ?: return@getOrPut PhoneContactBook()
                val json=JSONObject(raw); var book=PhoneContactBook(syncPolicy=ContactSyncPolicy.parse(json.optString("syncPolicy")))
                val favorites=json.optJSONArray("favorites") ?: JSONArray()
                for(i in 0 until minOf(100,favorites.length())) {
                    val a=favorites.optJSONArray(i) ?: continue
                    val contact=Contact(a.optString(0).take(256),a.optString(1))
                    if(!book.favorite(contact.number))book=book.toggle(contact) ?: book
                }
                val slots=json.optJSONObject("speedDial") ?: JSONObject()
                for(slot in 1..9)slots.optJSONArray(slot.toString())?.let { a -> book=book.assign(slot,Contact(a.optString(0).take(256),a.optString(1))) ?: book }
                book
            }.getOrDefault(PhoneContactBook())
        }
    }
    private fun saveContactBook(address:String,book:PhoneContactBook) {
        contactBooks[address]=book
        val favorites=JSONArray(); book.favorites.forEach { favorites.put(JSONArray(listOf(it.name,it.number))) }
        val slots=JSONObject(); book.speedDial.forEach { (slot,c) -> slots.put(slot.toString(),JSONArray(listOf(c.name,c.number))) }
        prefs.edit().putString("contact-book:$address",JSONObject().put("favorites",favorites).put("speedDial",slots).put("syncPolicy",book.syncPolicy.name).toString()).apply()
    }
    private fun reconcileContactBook() {
        val owner=bluetooth.address ?: return
        val old=contactBook(owner); val next=old.reconcile(bluetooth.contacts)
        if(next!=old)saveContactBook(owner,next)
    }
    private fun canEditBook(address:String)=bluetooth.address==address && bluetooth.linked && !policy.calling
    fun toggleFavorite(address:String,contact:Contact):Boolean {
        if(!canEditBook(address))return false
        val next=contactBook(address).toggle(contact) ?: return false
        saveContactBook(address,next); notifyChanged(); return true
    }
    fun assignSpeedDial(address:String,slot:Int,contact:Contact?):Boolean {
        if(!canEditBook(address))return false
        val next=contactBook(address).assign(slot,contact) ?: return false
        saveContactBook(address,next); notifyChanged(); return true
    }
    fun contactSyncPolicy(address:String,policy:ContactSyncPolicy):Boolean {
        if(!canEditBook(address))return false
        saveContactBook(address,contactBook(address).copy(syncPolicy=policy)); notifyChanged(); maybeAutomaticSync(); return true
    }
    fun dialForPhone(address:String,number:String):Boolean {
        if(!canEditBook(address))return false
        val safe=PhoneContactBook.key(number) ?: return false
        btText(7,safe); return true
    }
    private fun maybeAutomaticSync() {
        automaticSync.observe(bluetooth.address,bluetooth.linked)
        if(cacheLoading!=null && cacheLoading==bluetooth.address)return
        automaticSync.request(contactBook().syncPolicy,bluetooth.contacts.isNotEmpty(),syncing || requestedBluetoothPower!=null,policy.calling)?.let { beginSync(true) }
    }
    private fun saveCache() {
        val address=bluetooth.address ?: return
        val contacts=bluetooth.contacts; val recents=bluetooth.recents
        cacheGeneration++; cacheLoading=null
        cacheWorker.execute {
            val c=JSONArray(); contacts.forEach { c.put(JSONArray(listOf(it.name,it.number))) }
            val r=JSONArray(); recents.forEach { r.put(JSONArray(listOf(it.type,it.name,it.number,it.date))) }
            runCatching { cacheFiles.write(address,JSONObject().put("contacts",c).put("recents",r).toString()) }
        }
    }
    private fun loadCache() {
        val generation=++cacheGeneration
        val address=bluetooth.address
        cacheLoading=address
        if(address==null)return
        cacheWorker.execute {
            val cached=runCatching {
                cacheFiles.read(address)?.let { raw ->
                    val json=JSONObject(raw)
                    val c=json.getJSONArray("contacts"); val r=json.getJSONArray("recents")
                    (0 until c.length()).map { val a=c.getJSONArray(it); Contact(a.getString(0),a.getString(1)) } to
                        (0 until r.length()).map { val a=r.getJSONArray(it); RecentCall(a.getInt(0),a.getString(1),a.getString(2),a.getString(3)) }
                }
            }.getOrNull()
            main.post {
                if(generation!=cacheGeneration)return@post
                cacheLoading=null
                if(cached!=null && bluetooth.address==address)bluetooth=bluetooth.copy(contacts=cached.first,recents=cached.second)
                notifyChanged(); notifyPhone(); maybeAutomaticSync()
            }
        }
    }
    /** Runs once per start on [cacheWorker], ahead of every cache load, save and removal. */
    private fun migrateCache() {
        val legacy=prefs.all.filterKeys { it.startsWith("cache:") }
        if(legacy.isEmpty())return
        val moved=cacheFiles.migrate(legacy)
        if(moved.isNotEmpty())prefs.edit().apply { moved.forEach { remove(it) } }.commit()
    }
    /** Writes saved phone-mode choices (`mode:*`, `associate:*`); chosenMode() recomputes after any write. */
    private fun saveChoice(edit:SharedPreferences.Editor.()->Unit) {
        val editor=prefs.edit(); editor.edit(); editor.apply()
        synchronized(this) { modeRevision++ }
    }
    /** Serial access may need Android USB permission. An unknown phone is session-only. */
    private fun usbPhone(device:android.hardware.usb.UsbDevice)=dev.crown.headunit.projection.ProjectionUsb.applePhone(device) || dev.crown.headunit.projection.AndroidAutoUsbReceiver.candidate(device)
    /** The single attached projection-capable USB phone. [identity] stays null until USB permission allows reading the serial. */
    private data class UsbPhone(val identity:String?,val session:String?,val device:android.hardware.usb.UsbDevice?)
    /** Cleared by USB attach/detach broadcasts; refreshed by permission results and explicit phone choices. Guarded by this. */
    private var usbCache:UsbPhone?=null
    private fun readUsbPhone():UsbPhone {
        val device=context.getSystemService(UsbManager::class.java).deviceList.values.filter(::usbPhone).singleOrNull()
        return UsbPhone(device?.let { runCatching { it.serialNumber?.takeIf { s -> s.isNotBlank() }?.let { s -> "usb:$s" } }.getOrNull() },
            device?.let { "${it.deviceName}:${it.deviceId}" },device)
    }
    @Synchronized private fun currentUsb():UsbPhone=usbCache ?: readUsbPhone().also { usbCache=it }
    @Synchronized private fun refreshUsb():UsbPhone=readUsbPhone().also { usbCache=it }
    @Synchronized private fun usbChanged() { usbCache=null }
    fun usbIdentity():String?=currentUsb().identity
    private var projectionTransitionUntil=0L
    @Synchronized fun preserveProjectionChoice() {
        projectionTransitionUntil=android.os.SystemClock.elapsedRealtime()+12000
    }
    private fun requestUsbIdentity(attempt:Long=-1) {
        val manager=context.getSystemService(UsbManager::class.java)
        val fresh=readUsbPhone()
        // Permission granted outside the USB_IDENTITY request (for example by the attach dialog) makes the serial readable without a broadcast.
        if(synchronized(this) { (usbCache!=fresh).also { usbCache=fresh } })notifyChanged()
        val device=fresh.device ?: return
        if(!manager.hasPermission(device) && permissionSession!=fresh.session) {
            permissionSession=fresh.session
            val permission=PendingIntent.getBroadcast(context,23,Intent("dev.crown.headunit.USB_IDENTITY").setPackage(context.packageName).putExtra("projectionAttempt",attempt),PendingIntent.FLAG_UPDATE_CURRENT or (if(Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else 0))
            runCatching { manager.requestPermission(device,permission) }
        }
    }
    fun requestProjectionUsbAccess(attempt:Long) { main.post { permissionSession=null; requestUsbIdentity(attempt) } }
    /** Inputs to resolveMode(); chosenMode() returns the last result while they are equal. */
    private data class ModeInputs(val usb:UsbPhone,val address:String?,val sessionMode:PhoneMode?,val sessionUsb:String?,
        val sessionBluetooth:String?,val pendingPhoneChoice:Boolean,val transition:Boolean,val revision:Long)
    private var modeRevision=0L
    private var resolvedFor:ModeInputs?=null
    private var resolvedMode:PhoneMode?=null
    private fun modeInputs(transition:Boolean)=ModeInputs(currentUsb(),bluetooth.address,sessionMode,sessionUsb,sessionBluetooth,pendingPhoneChoice,transition,modeRevision)
    @Synchronized fun chosenMode():PhoneMode? {
        if(preview!=null) return sessionMode ?: if(bluetooth.linked)PhoneMode.BLUETOOTH else null
        val projection=dev.crown.headunit.projection.ProjectionService.instance?.snapshot
        // A newly attached USB phone cannot change the active wireless session's choice.
        // Explicit Bluetooth selection sets sessionMode first and still cancels that session.
        if(projection?.connected==true && projection.transport.wireless && sessionMode!=PhoneMode.BLUETOOTH)return PhoneMode.CARPLAY
        val transition=android.os.SystemClock.elapsedRealtime()<projectionTransitionUntil
        if(modeInputs(transition)==resolvedFor)return resolvedMode
        resolvedMode=resolveMode(transition); resolvedFor=modeInputs(transition)
        return resolvedMode
    }
    /** Called with the lock held. May save the choice for the current phones and queue a USB permission request. */
    private fun resolveMode(transition:Boolean):PhoneMode? {
        val usbNow=currentUsb(); val usb=usbNow.identity; val session=usbNow.session
        if(session==null && sessionMode!=null) {
            val address=bluetooth.address
            if(sessionBluetooth!=null && address!=sessionBluetooth) {
                sessionMode=null; sessionBluetooth=null; pendingPhoneChoice=false
            } else if(sessionBluetooth==null && address!=null) {
                sessionBluetooth=address
                val mode=sessionMode!!
                saveChoice { putString("mode:$address",mode.name) }
            }
        }
        if(sessionMode==PhoneMode.CARPLAY && transition) {
            sessionUsb=session
            if(usb!=null)saveChoice { putString("mode:$usb",PhoneMode.CARPLAY.name) }
            return sessionMode
        }
        if(session!=sessionUsb) {
            if(pendingPhoneChoice && session!=null) {
                pendingPhoneChoice=false; sessionUsb=session
                val mode=sessionMode
                if(usb!=null && mode!=null) saveChoice { putString("mode:$usb",mode.name) }
            } else { sessionMode=null; sessionUsb=session; sessionBluetooth=null; pendingPhoneChoice=false }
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
        val usbNow=refreshUsb()
        sessionUsb=usbNow.session; sessionBluetooth=bluetooth.address; sessionMode=mode; pendingPhoneChoice=sessionUsb==null
        val usb=usbNow.identity; val address=bluetooth.address
        val key=if(mode==PhoneMode.BLUETOOTH) address else usb ?: address
        saveChoice {
            if(key!=null) putString("mode:$key",mode.name)
            if(associateBluetooth && address!=null && usb!=null) { putString("associate:$usb",address); putString("mode:$address",mode.name) }
            // The current USB phone also remembers an explicit BT choice, preventing USB takeover.
            if(mode==PhoneMode.BLUETOOTH && usb!=null) putString("mode:$usb",mode.name)
        }
        associateOnPermission=if(associateBluetooth) address else null
        requestUsbIdentity()
        val selected=select(if(mode==PhoneMode.CARPLAY) AudioSource.CARPLAY else AudioSource.BLUETOOTH)
        if(mode==PhoneMode.BLUETOOTH) dev.crown.headunit.projection.ProjectionService.instance?.stopSession()
        else dev.crown.headunit.projection.ProjectionService.start(context,resume=true)
        return selected
    }
    /** Restore routing after exhausted recovery; never request music playback. */
    fun restoreProjectionRouting() {
        if(policy.selected==AudioSource.CARPLAY && !policy.calling) {
            policy.select(AudioSource.BLUETOOTH)
            systemCommand(0,AudioSource.BLUETOOTH.fytId); notifyChanged()
        } else policy.selected?.let { systemCommand(0,it.fytId) }
    }
    fun projectionSelected()=policy.projectionMayTakeAudio() && chosenMode()==PhoneMode.CARPLAY
    fun phoneLabel():String=when {
        preview?.projectionConnected==true -> if(preview.scenario==EmulatorMedia.Scenario.ANDROID_AUTO)"Android Auto" else "CarPlay"
        dev.crown.headunit.projection.ProjectionService.instance?.nativeState==4 && chosenMode()==PhoneMode.CARPLAY -> dev.crown.headunit.projection.ProjectionService.instance!!.phoneName
        bluetooth.musicConnected || bluetooth.linked -> "Bluetooth audio"
        else -> "Link Phone"
    }
    companion object {
        private const val INTERNAL_PERMISSION="dev.crown.headunit.permission.INTERNAL"
        private const val SYNC_IDLE_MS=60_000L
        private const val SYNC_LIMIT_MS=600_000L
        @Volatile private var instance:MediaRepository?=null
        fun get(context:Context):MediaRepository=instance ?: synchronized(this) { instance ?: MediaRepository(context.applicationContext).also { instance=it; it.start() } }
    }
}
