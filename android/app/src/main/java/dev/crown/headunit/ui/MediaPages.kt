package dev.crown.headunit.ui

import android.app.*
import android.content.*
import android.graphics.Paint
import android.view.*
import android.widget.*
import dev.crown.headunit.media.*
import dev.crown.headunit.model.PhoneAction
import dev.crown.headunit.R

/** Native 720p media pages, using the same Crown controls and a clipped content viewport. */
class MediaPages(private val activity:Activity,private val surface:CrownSurface,private val fonts:CrownFonts,
    private val page:String,private val navigate:(String)->Unit,private val back:()->Unit,private val navigateTab:(String)->Unit=navigate,private val openAction:(ActionScreen)->Unit) {
    private val media=MediaRepository.get(activity)
    private val updates=mutableListOf<()->Unit>()
    private var listSignature=""
    private var pendingCarPlayAssociation:Boolean?=null
    fun carPlayPermissionResult(granted:Boolean) {
        val associate=pendingCarPlayAssociation ?: return
        pendingCarPlayAssociation=null
        if(granted) chooseCarPlay(associate) else toast("Location access is required by Android for automatic CarPlay Wi-Fi setup")
    }
    private val observer:()->Unit={ updates.toList().forEach { it() } }
    private val main=android.os.Handler(android.os.Looper.getMainLooper())
    // Projection runs independently of FYT Bluetooth callbacks.
    private val refreshConnection=object:Runnable {
        override fun run() { observer(); main.postDelayed(this,1000) }
    }
    fun attach() { media.observe(observer); if(page=="PHONE_LINK") main.post(refreshConnection) }
    fun close() { media.unobserve(observer); main.removeCallbacksAndMessages(null) }
    private fun toast(text:String)=Toast.makeText(activity,text,Toast.LENGTH_LONG).show()
    private fun btn(text:String,x:Int,y:Int,w:Int,h:Int,indicator:Boolean=false,click:()->Unit):CrownButton {
        val v=CrownButton(activity,fonts,w,h,text,indicator=indicator).apply { textSizeOverride=37.8f }
        surface.place(v,x,y,w+8,h+8); v.setOnClickListener { click() }; return v
    }
    private fun text(value:String,x:Int,y:Int,w:Int,h:Int,size:Float=28f,mono:Boolean=false):CrownLabel {
        val v=CrownLabel(activity,fonts,w,h,value,size,mono,false,Paint.Align.CENTER).apply { ellipsize=true }
        surface.place(v,x,y,w,h); return v
    }
    private fun live(v:CrownButton,ready:()->Boolean) { updates.add { v.actionAvailable=ready() } }
    private fun select(source:AudioSource,action:()->Unit={}) { if(if(source==AudioSource.BLUETOOTH) media.choosePhone(PhoneMode.BLUETOOTH) else media.select(source)) action() else toast("Finish the call before changing audio source") }
    fun build() {
        if(page.startsWith("BT_") && page!="BT_MUSIC") telephoneMenu()
        when(page) {
            "RADIO"->radio();"RADIO_SETTINGS"->radioSettings();"PHONE_LINK"->phoneLink()
            "BT_MUSIC"->music();"BT_DEVICES"->devices()
            "BT_PHONE"->phone();"BT_CONTACTS"->contacts(false);"BT_RECENTS"->contacts(true)
            "BT_SETTINGS"->bluetoothSettings()
        }
    }
    private fun radio() {
        val band=btn("Band",66,118,195,84) {
            val options=mutableListOf("FM1","FM2","FM3")
            if(media.radio.values[29]!=0) options.addAll(listOf("AM1","AM2"))
            openAction(ActionScreen("radio-band","Band",options=options,selected=options.indexOf(media.radio.bandName)))
        }
        val bandLabel=text("",288,114,150,80,35f)
        val frequency=text("—",448,103,510,135,84f,true)
        btn("Settings",994,118,220,84) { navigate("RADIO_SETTINGS") }
        val station=text("",288,235,700,42,30f)
        val detail=text("",66,285,1148,44,24f)
        updates.add {
            val s=media.radio; bandLabel.value=s.bandName; frequency.value=s.formatFrequency()
            station.value=s.station.ifBlank { if(s.fm==true) "MHz" else if(s.fm==false) "kHz" else "" }
            detail.value=if(!s.connected) "Connecting to radio…" else if(s.values[22]==1) "Searching…" else if(s.values[20]==1) "Scanning; tap Scan to stop" else s.text
        }
        live(band) { media.radio.ready && !media.policy.calling }
        listOf("Seek ‹" to 6,"Tune −" to 4,"Tune +" to 3,"Seek ›" to 5).forEachIndexed { index,entry ->
            val b=btn(entry.first,66+index*294,345,266,78) { select(AudioSource.RADIO) { media.radioCommand(entry.second) } }
            live(b) { media.radio.ready && !media.policy.calling }
        }
        repeat(6) { index ->
            val b=btn("—",66+index*194,447,178,74) {
                val key=media.radio.presetOffset?.plus(index) ?: return@btn
                select(AudioSource.RADIO) { media.radioCommand(7,key) }
            }
            b.contentDescription="Preset ${index+1}; hold to save"
            b.setOnLongClickListener {
                val key=media.radio.presetOffset?.plus(index)
                if(key!=null && media.radio.frequency!=null) { media.radioCommand(8,key); toast("Preset ${index+1} saved") }
                true
            }
            updates.add {
                val s=media.radio; val key=s.presetOffset?.plus(index)
                b.displayLabel=s.formatFrequency(s.presets[key]); b.selectedState=key!=null && s.values[3]==key
                b.actionAvailable=s.ready && !media.policy.calling
            }
        }
        val direct=btn("Direct tune",66,548,364,60) { directTune() }
        val scan=btn("Scan",458,548,364,60) { select(AudioSource.RADIO) { media.radioCommand(9) } }
        val store=btn("Autostore",850,548,364,60) {
            openAction(ActionScreen("radio-autostore","Autostore","Replace this band’s saved presets with found stations?",options=listOf("Store"),confirm=true))
        }
        listOf(scan,store).forEach { live(it) { media.radio.ready && !media.policy.calling } }
        live(direct) { media.radio.ready && media.radio.minimum!=null && !media.policy.calling }
    }
    private fun directTune() {
        val s=media.radio
        openAction(ActionScreen("radio-tune","Direct tune","${if(s.fm==true) "MHz" else "kHz"} · ${s.formatFrequency(s.minimum)}–${s.formatFrequency(s.maximum)}",value=s.formatFrequency(),numeric=true))
    }
    private fun phoneStatus() {
        val view=PhoneStatusView(activity)
        surface.place(view,1048,9,166,72)
        updates.add { view.update(media.bluetooth) }
    }
    private fun telephoneMenu() {
        phoneStatus()
        listOf("Audio" to "BT_MUSIC","Telephone" to "BT_PHONE","Phone book" to "BT_CONTACTS","Call log" to "BT_RECENTS","Settings" to "BT_SETTINGS").forEachIndexed { i,item ->
            btn(item.first,66,238+i*74,232,60) { navigateTab(item.second) }.selectedState=page==item.second
        }
    }
    private fun phoneLink() {
        val status=text("",66,142,1148,80,35f)
        val bt=btn("BT audio",62,296,548,130,indicator=true) {
            if(media.choosePhone(PhoneMode.BLUETOOTH)) navigate(if(media.bluetooth.linked || media.bluetooth.musicConnected) "BT_MUSIC" else "BT_DEVICES") else toast("Finish the call before changing phone mode")
        }
        val cp=btn("Phone projection",662,296,548,130,indicator=true) {
            if(media.policy.calling) { toast("Finish the call before changing phone mode"); return@btn }
            if(media.bluetooth.address!=null && activity.getSystemService(android.hardware.usb.UsbManager::class.java).deviceList.values.any { it.vendorId==0x05ac })
                openAction(ActionScreen("phone-associate","Remember phone","Is the USB iPhone also ${media.bluetooth.name.ifBlank { "the Bluetooth phone" }}?",options=listOf("Same phone","Different phone")))
            else chooseCarPlay(false)
        }
        bt.ellipsizeLabel=true
        val disconnect=btn("Disconnect phone",362,474,548,90) {
            if(media.policy.calling) toast("Finish the call before disconnecting") else {
                if(dev.crown.headunit.EmulatorPreview.enabled) media.previewScenario(EmulatorMedia.Scenario.DISCONNECTED)
                else dev.crown.headunit.projection.ProjectionService.instance?.stopSession()
                media.btCommand(31,0); media.btCommand(13,1)
            }
        }
        updates.add {
            val s=media.bluetooth
            val projection=media.projectionConnected
            val projectionName=media.phoneLabel().takeIf { it=="CarPlay" || it=="Android Auto" } ?: "Phone projection"
            status.value=when {
                projection -> "$projectionName connected"
                s.linked || s.musicConnected -> s.name.ifBlank { "Bluetooth phone connected" }.uppercase(java.util.Locale.ROOT)
                else -> "No phone connected"
            }
            bt.displayLabel=if(s.linked || s.musicConnected) "BT: ${s.name.ifBlank { "Phone" }}" else "BT audio"
            bt.contentDescription=if(s.linked || s.musicConnected) "Bluetooth audio: ${s.name.ifBlank { "Phone" }}" else "Bluetooth audio"
            bt.actionAvailable=!media.policy.calling; cp.actionAvailable=!media.policy.calling
            bt.selectedState=media.chosenMode()==PhoneMode.BLUETOOTH; cp.selectedState=media.chosenMode()==PhoneMode.CARPLAY
            cp.displayLabel=if(projection) projectionName else "Phone projection"
            disconnect.actionAvailable=s.canDisconnectPhone(projection,media.policy.calling)
        }
    }
    fun chooseCarPlay(associate:Boolean) {
        if(dev.crown.headunit.EmulatorPreview.enabled) { if(media.choosePhone(PhoneMode.CARPLAY)) navigate("PROJECTION"); return }
        val usb=activity.getSystemService(android.hardware.usb.UsbManager::class.java).deviceList.values.any { it.vendorId==0x05ac }
        if(!usb && activity.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingCarPlayAssociation=associate
            activity.requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION,android.Manifest.permission.ACCESS_COARSE_LOCATION),41)
            
            return
        }
        if(!dev.crown.headunit.projection.ProjectionService.stockDisabled(activity)) { toast("CarPlay needs the existing headunit setup first"); return }
        if(media.choosePhone(PhoneMode.CARPLAY,associate)) navigate("PROJECTION")
    }
    private fun music() {
        phoneStatus()
        surface.place(BluetoothCoverView(activity),66,132,320,320)
        surface.place(BluetoothMetadataPanel(activity),426,132,788,340)
        fun metadata(name:String,y:Int):CrownLabel = text("—",510,y,676,110,37.8f).apply { contentDescription=name }
        val artist=metadata("Artist",132)
        val track=metadata("Title",242)
        val album=metadata("Album",352)
        btn("Select phone",66,472,320,64) { navigate("BT_DEVICES") }
        btn("Phone settings",66,552,320,64) { navigate("BT_SETTINGS") }
        fun transport(icon:Int,x:Int,description:String,click:()->Unit):CrownButton {
            val b=CrownButton(activity,fonts,164,72,iconId=icon,description=description)
            surface.place(b,x,544,172,80); b.setOnClickListener { click() }; return b
        }
        val prev=transport(R.drawable.media_previous,426,"Previous track") { select(AudioSource.BLUETOOTH) { media.btCommand(0) } }
        val play=transport(R.drawable.media_play,610,"Play") {
            select(AudioSource.BLUETOOTH) { media.btCommand(if(media.bluetooth.playing)3 else 27); if(!media.bluetooth.musicConnected) media.btCommand(31,1) }
        }
        val next=transport(R.drawable.media_next,794,"Next track") { select(AudioSource.BLUETOOTH) { media.btCommand(1) } }
        btn("Sound",978,544,236,72) { navigate("EQUALIZER") }
        updates.add {
            val s=media.bluetooth
            artist.value=s.artist.ifBlank { "—" }; artist.contentDescription="Artist ${artist.value}"
            track.value=s.title.ifBlank { "—" }; track.contentDescription="Title ${track.value}"
            album.value=s.album.ifBlank { "—" }; album.contentDescription="Album ${album.value}"
            play.displayIcon=if(s.playing) R.drawable.media_pause else R.drawable.media_play
            play.contentDescription=if(s.playing) "Pause" else "Play"
        }
        listOf(prev,play,next).forEach { live(it) { (media.bluetooth.linked || media.bluetooth.musicConnected) && !media.policy.calling } }
    }
    private fun clippedList(x:Int,y:Int,w:Int,h:Int):LinearLayout {
        val rows=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL }
        val scroll=ScrollView(activity).apply { clipChildren=true; clipToPadding=true; addView(rows); CrownControlStyle.scroll(this) }
        val viewport=CrownScrollViewport(activity,scroll)
        surface.place(viewport,x,y,w,h); return rows
    }
    private fun row(rows:LinearLayout,title:String,detail:String,click:(()->Unit)?=null,hold:(()->Unit)?=null):SettingsRow =
        SettingsRow(activity,fonts,title,detail,boxed=click!=null).also { r ->
            rows.addView(r); click?.let { r.navigation(it) }
            hold?.let { r.setOnLongClickListener { it(); true } }
        }
    private fun devices() {
        val status=text("",330,128,884,62,28f).apply { ellipsize=true }
        val rows=clippedList(330,212,884,290)
        updates.add {
            val s=media.bluetooth
            status.value=when {
                s.discovering -> "Searching…"
                !s.connected -> "Bluetooth unavailable"
                else -> listOfNotNull(s.localName.takeIf { it.isNotBlank() },
                    s.pin.takeIf { it.isNotBlank() }?.let { "PASS-KEY: $it" }).joinToString("  ").ifBlank { "Bluetooth" }
            }
            val signature=s.devices.toString()+s.address+s.linked+s.phone.phase
            if(signature!=listSignature) {
                listSignature=signature; rows.removeAllViews()
                if(s.devices.isEmpty()) row(rows,"No devices","")
                s.devices.values.sortedWith(compareByDescending<BtDevice> { it.paired }.thenBy { it.name }).forEach { device ->
                    row(rows,device.name,if(s.address==device.address && s.linked) "Connected" else if(device.paired) "Registered" else "Available",{
                        if(media.policy.calling) toast("Finish the call before changing phones") else {
                            val connected=s.address==device.address && s.linked
                            val options=if(device.paired) arrayOf(if(connected) "Disconnect" else "Connect","Delete") else arrayOf("Register")
                            openAction(ActionScreen("phone-device",device.name,options=options.toList(),args=listOf(device.address,connected.toString())))
                        }
                    })
                }
            }
        }
        val scan=btn("Register",330,526,270,80) { if(media.bluetooth.discovering) media.btCommand(20,0) else media.discover() }
        val disconnect=btn("Disconnect",637,526,270,80) { media.btCommand(13,1) }
        btn("Done",944,526,270,80) { back() }
        updates.add { scan.displayLabel=if(media.bluetooth.discovering) "Cancel" else "Register" }
        live(scan) { media.bluetooth.connected && !media.policy.calling }
        live(disconnect) { media.bluetooth.linked && !media.policy.calling }
        media.queryDevices()
    }
    private fun dial(number:String) {
        if(number.isBlank() || number.length>64 || number.any { it !in "0123456789+*# ()-" }) { toast("Enter a phone number"); return }
        if(!media.bluetooth.linked) { toast("Connect a Bluetooth phone first"); return }
        if(media.policy.calling) { toast("A call is already in progress"); return }
        openAction(ActionScreen("phone-dial","Call",number,options=listOf("Call"),args=listOf(number),confirm=true))
    }
    private fun phone() {
        val number=EditText(activity).apply {
            typeface=fonts.tabular; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,42f)
            setTextColor(CrownPalette.cream); background=CrownControlStyle.field()
            inputType=android.text.InputType.TYPE_CLASS_PHONE; gravity=Gravity.CENTER; includeFontPadding=false
            setSingleLine(); showSoftInputOnFocus=false; filters=arrayOf(android.text.InputFilter.LengthFilter(64))
            setPadding(18,0,18,0); contentDescription="Telephone number"
        }
        surface.place(number,330,144,708,72)
        val erase=btn("◀",1062,144,152,72) { if(!media.bluetooth.phone.active && number.text.isNotEmpty()) number.text.delete(number.text.length-1,number.text.length) }
        erase.contentDescription="Delete digit"
        erase.setOnLongClickListener { if(!media.bluetooth.phone.active) number.text.clear(); true }
        listOf("1","2","3","4","5","6","7","8","9","*","0","#").forEachIndexed { i,key ->
            val digit=btn(key,330+(i%3)*244,244+(i/3)*92,220,76) {
                if(media.bluetooth.phone.phase in listOf(5,7)) media.btCommand(6,when(key) { "*"->13;"#"->14;else->key.toInt()+2 }) else if(!media.bluetooth.phone.active) number.append(key)
            }
            live(digit) { !media.bluetooth.phone.active || media.bluetooth.phone.phase in listOf(5,7) }
        }
        val end=btn("End",1062,244,152,76) { media.phoneAction(PhoneAction.END) }
        val route=btn("Audio",1062,336,152,76) { media.phoneAction(PhoneAction.AUDIO) }
        val mute=btn("Mute",1062,428,152,76) { media.phoneAction(PhoneAction.MUTE) }
        val answer=CrownButton(activity,fonts,152,76,iconId=R.drawable.telephone_call,description="Call")
        surface.place(answer,1062,520,160,84)
        answer.setOnClickListener { if(media.bluetooth.phone.ringing) media.phoneAction(PhoneAction.ANSWER) else dial(number.text.toString()) }
        number.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { erase.actionAvailable=!media.bluetooth.phone.active && !s.isNullOrEmpty(); answer.actionAvailable=media.bluetooth.linked && (!media.bluetooth.phone.active && !s.isNullOrEmpty() || media.bluetooth.phone.ringing) }
            override fun afterTextChanged(s:android.text.Editable?) {}
        })
        updates.add {
            val p=media.bluetooth.phone
            answer.contentDescription=if(p.ringing) "Answer" else "Call"
            answer.actionAvailable=media.bluetooth.linked && (!p.active && number.text.isNotEmpty() || p.ringing)
            answer.selectedState=p.ringing
            end.actionAvailable=p.active; route.actionAvailable=p.active; mute.actionAvailable=p.active && p.muted!=null
            mute.selectedState=p.muted==true
            if(p.active && p.number!=null && number.text.toString()!=p.number) number.setText(p.number)
            number.isEnabled=!p.active; erase.actionAvailable=!p.active && number.text.isNotEmpty()
        }
    }
    private fun contacts(history:Boolean) {
        val sync=btn("Transfer",950,132,264,72) {
            if(!(if(history) media.syncHistory() else media.syncContacts())) toast("Connect a phone and wait for the current sync to finish")
        }
        live(sync) { media.bluetooth.linked && media.bluetooth.address!=null && !media.syncing && !media.policy.calling }
        val status=text("",330,564,884,44,23f).apply { ellipsize=true }
        var filter=""
        val search=EditText(activity).apply {
            typeface=fonts.light; setTextColor(CrownPalette.cream); setHintTextColor(CrownPalette.cream)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,28f); hint="Search"
            setSingleLine(); setPadding(18,0,18,0); background=CrownControlStyle.field()
            inputType=android.text.InputType.TYPE_CLASS_TEXT
        }
        surface.place(search,330,132,590,72)
        var entries=emptyList<Triple<String,String,String>>()
        val list=ListView(activity).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT); CrownControlStyle.scroll(this)
            divider=android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT); dividerHeight=12
            clipChildren=true; clipToPadding=true
        }
        val adapter=object:BaseAdapter() {
            override fun areAllItemsEnabled()=false
            override fun isEnabled(position:Int)=media.bluetooth.linked && !media.policy.calling && entries[position].third.isNotBlank()
            override fun getCount()=entries.size
            override fun getItem(position:Int)=entries[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int,reused:View?,parent:ViewGroup):View {
                val item=entries[position]
                val view=(reused as? SettingsRow) ?: SettingsRow(activity,fonts,"","").apply {
                    layoutParams=AbsListView.LayoutParams(-1,132)
                    navigation { }; isClickable=false; isFocusable=false
                }
                view.title.text=item.first; view.subtitle.text=item.second
                view.background=if(item.third.isBlank()) null else CrownControlStyle.row()
                view.getChildAt(1).visibility=if(isEnabled(position)) View.VISIBLE else View.GONE
                return view
            }
        }
        list.adapter=adapter
        list.setOnItemClickListener { _,_,position,_ -> entries.getOrNull(position)?.third?.takeIf { it.isNotBlank() }?.let(::dial) }
        surface.place(CrownScrollViewport(activity,list),330,226,884,318)
        updates.add {
            val s=media.bluetooth; status.value=s.syncMessage.substringBefore(';')
            val signature=(if(history) s.recents else s.contacts).hashCode().toString()+s.address+filter+s.linked+media.policy.calling
            if(signature!=listSignature) {
                listSignature=signature
                entries=if(history) s.recents.reversed().map { r -> Triple(r.name.ifBlank { r.number },"${when(r.type){4->"Outgoing";5->"Incoming";else->"Missed"}}   ${r.number}   ${r.date}",r.number) }
                    else s.contacts.map { c -> Triple(c.name,c.number,c.number) }
                entries=entries.filter { (it.first+" "+it.second).contains(filter,true) }
                if(entries.isEmpty()) entries=listOf(Triple(if(filter.isNotBlank()) "No matches" else if(history) "No recent calls" else "No contacts","",""))
                adapter.notifyDataSetChanged()
            }
        }
        search.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { filter=s?.toString().orEmpty(); observer() }
            override fun afterTextChanged(s:android.text.Editable?) {}
        })
    }

    private fun radioSettings() {
        val programmeTypes=arrayOf("None","News","Affairs","Information","Sport","Education","Drama","Culture","Science","Varied","Pop music","Rock music","Easy listening","Light classical","Classical","Other music","Weather","Finance","Children","Social affairs","Religion","Phone-in","Travel","Leisure","Jazz","Country","National music","Oldies","Folk","Documentary","Test","Alarm")
        val rows=clippedList(66,116,1148,500)
        val unavailable=row(rows,"Radio settings unavailable","")
        fun flag(name:String,callback:Int,command:Int) {
            var value:Int?=null
            val r=SettingsRow(activity,fonts,name,""); rows.addView(r)
            val button=r.toggle(fonts) { value?.let { media.radioCommand(command,if(it==0)1 else 0) } }
            updates.add {
                value=media.radio.values[callback]
                button.selectedState=value!=null && value!=0
                r.showAction(media.radio.connected && value!=null && (callback !in listOf(6,9) || (media.radio.fm==true && media.radio.values[15]==1)))
            }
        }
        val region=row(rows,"Region","",{
            openAction(ActionScreen("radio-region","Radio region",options=listOf("USA","Latin America","Europe / China","OIRT","Japan"),selected=media.radio.values[2] ?: -1))
        })
        updates.add { region.subtitle.text=arrayOf("USA","Latin America","Europe / China","OIRT","Japan").getOrNull(media.radio.values[2] ?: -1) ?: "Not available"; region.showAction(media.radio.ready) }
        flag("Automatic sensitivity",19,15)
        listOf("AM sensitivity" to 17,"FM sensitivity" to 18).forEach { (name,code) ->
            val r=row(rows,name,"",{
                openAction(ActionScreen("radio-sensitivity",name,options=listOf("Increase","Decrease"),args=listOf(if(code==17)"0" else "1")))
            })
            updates.add { r.subtitle.text=media.radio.values[code]?.toString() ?: "Not available"; r.showAction(media.radio.connected && media.radio.values[code]!=null) }
        }
        flag("Local reception",23,18); flag("Stereo",21,17); flag("RDS",15,16)
        flag("Alternative frequencies",6,20); flag("Traffic announcements",9,19)
        val pty=row(rows,"Programme type","",{
            openAction(ActionScreen("radio-programme","Programme type",options=programmeTypes.toList(),selected=media.radio.values[5] ?: -1))
        })
        updates.add { pty.subtitle.text=media.radio.values[5]?.let { programmeTypes.getOrNull(it) ?: "None" } ?: "Not available"; pty.showAction(media.radio.connected && media.radio.fm==true && media.radio.values[15]==1 && media.radio.values[5]!=null) }
        row(rows,"RDS search","Search using the current RDS options",{ if(media.radio.values[15]==1) media.radioCommand(22,2) }).also { r -> updates.add { r.showAction(media.radio.connected && media.radio.fm==true && media.radio.values[15]==1) } }
        updates.add { unavailable.visibility=if(rows.childrenAvailableExcept(unavailable)) View.GONE else View.VISIBLE }
    }
    private fun bluetoothSettings() {
        val rows=clippedList(330,128,884,480)
        fun setting(label:String,value:()->String,available:()->Boolean,action:()->Unit) {
            val r=SettingsRow(activity,fonts,label,""); rows.addView(r)
            val change=CrownButton(activity,fonts,176,64,"Change").apply { textSizeOverride=37.8f }
            r.addView(change,LinearLayout.LayoutParams(184,72)); change.setOnClickListener { action() }
            updates.add { r.subtitle.text=value(); change.actionAvailable=available(); r.showAction(available()) }
        }
        row(rows,"Select phone","",{ navigate("BT_DEVICES") })
        setting("Device name",{media.bluetooth.localName.ifBlank { "—" }},{media.bluetooth.connected}) {
            openAction(ActionScreen("phone-name","Device name","Name of this headunit",value=media.bluetooth.localName))
        }
        setting("PASS-KEY",{media.bluetooth.pin.ifBlank { "—" }},{media.bluetooth.connected}) {
            openAction(ActionScreen("phone-pin","PASS-KEY","4–16 digits",value=media.bluetooth.pin,numeric=true))
        }
        val answerRow=SettingsRow(activity,fonts,"Auto-answer","Answer Bluetooth calls automatically"); rows.addView(answerRow)
        val answerToggle=answerRow.toggle(fonts,884) { media.bluetooth.values[20]?.let { media.btCommand(28,if(it>0)-1 else 5) } }
        updates.add {
            val value=media.bluetooth.values[20]
            answerRow.showAction(media.bluetooth.connected && value!=null)
            answerToggle.selectedState=value!=null && value>0
        }
        setting("Microphone",{media.bluetooth.values[32]?.let { if(it==0) "Normal" else "High" } ?: "—"},{media.bluetooth.connected && media.bluetooth.values[32]!=null}) {
            openAction(ActionScreen("phone-microphone","Microphone",options=listOf("Normal","High"),selected=media.bluetooth.values[32] ?: -1))
        }
        setting("Ring volume",{media.bluetooth.values[33]?.toString() ?: "—"},{media.bluetooth.connected && media.bluetooth.values[33]!=null}) {
            openAction(ActionScreen("phone-ring","Ring volume","0–10",value=media.bluetooth.values[33]?.toString().orEmpty(),numeric=true))
        }
    }
}
