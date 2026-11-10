package dev.crown.headunit

import android.app.Activity
import android.os.Bundle
import android.view.SurfaceView
import android.view.SurfaceHolder
import dev.crown.headunit.projection.AutoVideoDecoder
import dev.crown.headunit.projection.AndroidAutoSession
import dev.crown.headunit.projection.OemAutoRuntime
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Shell-only test of the real installed receiver's Java/JNI contract without a phone. */
class AndroidAutoProbeActivity:Activity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val surface=SurfaceView(this)
        surface.holder.setFixedSize(1280,720)
        val ready=java.util.concurrent.CountDownLatch(1)
        surface.holder.addCallback(object:SurfaceHolder.Callback {
            override fun surfaceCreated(holder:SurfaceHolder) { ready.countDown() }
            override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int) {}
            override fun surfaceDestroyed(holder:SurfaceHolder) {}
        })
        setContentView(surface)
        val path=intent.getStringExtra("apk")
        val worker=Executors.newSingleThreadExecutor()
        worker.execute {
            val events=mutableListOf<String>()
            val result=JSONObject()
            result.put("requestId",intent.getStringExtra("requestId"))
            var session:AndroidAutoSession?=null
            var decoder:AutoVideoDecoder?=null
            var peer:java.net.Socket?=null
            try {
                check(dev.crown.headunit.projection.ProjectionService.instance?.androidAutoActive!=true) { "Disconnect Android Auto before running the receiver probe" }
                val runtime=OemAutoRuntime(this,path)
                WirelessHandoverProbe.verify(this)
                result.put("wirelessHandoverFixturePreservesOldSocketAndGuardsCommit",true)
                result.put("wirelessHandoverFixtureScope","Direct production receiver methods with synthetic discovery state and real IPv4/IPv6 loopback sockets; no serial/RFCOMM discovery, HFP transfer or phone identity verification")
                var bondServiceReads=0
                val deniedBonds=object:android.content.ContextWrapper(this) {
                    override fun checkSelfPermission(permission:String)=if(permission in listOf(android.Manifest.permission.BLUETOOTH,android.Manifest.permission.BLUETOOTH_CONNECT))android.content.pm.PackageManager.PERMISSION_DENIED else super.checkSelfPermission(permission)
                    override fun getSystemService(name:String):Any? {bondServiceReads++;return super.getSystemService(name)}
                }
                check(!dev.crown.headunit.projection.FrameworkBondInventory.read(deniedBonds).known && bondServiceReads==0)
                result.put("deniedBondPermissionDoesNotReadAdapterOrClaimEmpty",true)
                val userEvents=mutableListOf<Pair<String,Any?>>()
                val protocol="com.google.android.projection.protocol."
                var sessionTransport:Any?=null
                val credentials=runtime.credentials
                val userCar=dev.crown.headunit.projection.AndroidAutoIdentity.carInfo(runtime,
                    dev.crown.headunit.projection.AndroidAutoIdentity.read(this),0)
                val userReceiver=runtime.new("dev.crown.auto.UserReceiver",
                    runtime.proxy(protocol+"GalReceiver\$AppMessageListener") { _,_->null },
                    runtime.proxy(protocol+"GalReceiver\$AudioFocusListener") { _,_->null },
                    runtime.proxy(protocol+"GalReceiver\$ProjectedModeIconReceiver") { _,_->null },
                    runtime.proxy(protocol+"GalReceiver\$ByeByeHandler") { _,_->null },
                    android.os.Handler(android.os.Looper.getMainLooper()),userCar,
                    credentials[0],credentials[1],credentials[2],java.util.function.BiConsumer<String,Any?> { kind,device ->userEvents.add(kind to device) })
                try {
                    val nativePointer=runtime.type(protocol+"GalReceiver").getDeclaredField("mNativeGalReceiver").apply {isAccessible=true}.getLong(userReceiver)
                    check(nativePointer!=0L)
                    val device=runtime.new(protocol+"GalReceiver\$ConnectedDevice","Fixture Android phone",17)
                    runtime.call(userReceiver,"carConnectedDevicesRequestCallback")
                    runtime.call(userReceiver,"userSwitchRequestCallback",device)
                    runtime.call(userReceiver,"userSwitchRequestCallback",null)
                    check(userEvents.size==3 && userEvents[0]==("devices" to null) && userEvents[1].second===device && userEvents[2]==("switch" to null))
                    check(runtime.field(device,"deviceId")==17)
                    runtime.call(userReceiver,"retireUserCallbacks")
                    runtime.call(userReceiver,"carConnectedDevicesRequestCallback")
                    runtime.call(userReceiver,"userSwitchRequestCallback",device)
                    check(userEvents.size==3)
                    result.put("userReceiverNativeConstruction",true).put("userReceiverJavaCallbackIdentityAndRetirement",true)
                    result.put("userReceiverScope","Captured JNI initialization/shutdown and direct Java callbacks; actual native request delivery and device transfer unverified")
                } finally {runtime.call(userReceiver,"destroy")}
                val sessionContext=if(intent.getBooleanExtra("denyGps",false))object:android.content.ContextWrapper(this) {
                    override fun checkSelfPermission(permission:String)=if(permission==android.Manifest.permission.ACCESS_FINE_LOCATION)android.content.pm.PackageManager.PERMISSION_DENIED else super.checkSelfPermission(permission)
                } else this
                val ownerThread=Thread.currentThread()
                val notices=mutableListOf<String?>()
                val sessionDeviceRequests=mutableListOf<Pair<String,Any?>>()
                val fixtureAddress="12:34:56:78:90:01"
                val fixtureOther="12:34:56:78:90:02"
                val deviceFixture=dev.crown.headunit.media.BluetoothState(connected=true,values=mapOf(31 to 1),
                    address=fixtureOther,phone=dev.crown.headunit.model.PhoneState(phase=2),devices=mapOf(
                        fixtureAddress to dev.crown.headunit.media.BtDevice(fixtureAddress,"Duplicate fixture",true),
                        fixtureOther to dev.crown.headunit.media.BtDevice(fixtureOther,"Duplicate fixture",true)))
                var switchAttempts=0
                var switchCompletion:((dev.crown.headunit.projection.AutoSwitchStatus)->Unit)?=null
                session=AndroidAutoSession(sessionContext,runtime,{ action -> if(Thread.currentThread()===ownerThread)action() else worker.execute(action) },
                    { synchronized(events) { events.add(it) } },{}, { _,_ -> },phoneNotice={ notices.add(it) },
                    deviceRequest={ kind,device -> sessionDeviceRequests.add(kind to device) },deviceState={deviceFixture},
                    deviceInventory={state -> dev.crown.headunit.projection.AutoDeviceInventory(state,state.devices.values.toList(),true)},
                    switchPhone={ _,done -> switchAttempts++;switchCompletion=done },disconnected={})
                val wireless=intent.getBooleanExtra("wireless",false)
                val network=if(wireless)dev.crown.headunit.projection.AutoWifiNetwork("Emulator-only-test","emulator-only-password","192.168.43.1","12:34:56:78:90:ab",0,1) else null
                val updates=mutableListOf<dev.crown.headunit.projection.ProjectionNowPlayingUpdate>()
                val listener=runtime.new("dev.crown.auto.MediaListener",java.util.function.BiConsumer<String,Array<Any?>> { kind,args ->
                    when(kind) {
                        "metadata" -> updates.add(dev.crown.headunit.projection.ProjectionNowPlayingUpdate(title=args[0] as String,
                            album=args[1] as String,artist=args[2] as String,durationMs=dev.crown.headunit.projection.AndroidAutoMetadata.milliseconds(args[4] as Int)))
                        "status" -> updates.add(dev.crown.headunit.projection.AndroidAutoMetadata.status(args[0] as Int,2,3,1,args[1] as Int,
                            args[2] as Boolean,args[3] as Boolean,args[4] as Boolean))
                    }
                })
                runtime.call(listener,"onMediaMetadata","Fixture track","Fixture album","Fixture artist",byteArrayOf(),"",40,0)
                runtime.call(listener,"onMediaStatus",2,"",5,true,false,false)
                check(updates[0].title=="Fixture track" && updates[0].durationMs==40000)
                check(updates[1].playbackStatus==1 && updates[1].elapsedMs==5000)
                result.put("metadataBridge",true)
                check(runtime.type("com.google.android.projection.protocol.InputSource").getMethod("sendKeyEvent",android.view.KeyEvent::class.java)!=null)
                result.put("keyEventLinkage",true)
                val identity=dev.crown.headunit.projection.AndroidAutoIdentity.read(sessionContext)
                for(side in 0..1) {
                    val car=dev.crown.headunit.projection.AndroidAutoIdentity.carInfo(runtime,identity,side)
                    check(listOf("manufacturer","model","modelYear").all { runtime.field(car,it)=="" })
                    check(runtime.field(car,"driverPosition")==side && runtime.field(car,"vehicleId")==identity.vehicleId)
                    check(runtime.field(car,"headUnitMake")==identity.headUnitMake && runtime.field(car,"headUnitModel")==identity.headUnitModel)
                    check(runtime.field(car,"headUnitSoftwareBuild")==identity.headUnitSoftwareBuild && runtime.field(car,"headUnitSoftwareVersion")==identity.headUnitSoftwareVersion)
                    check(runtime.field(car,"displayName")==identity.displayName && runtime.field(car,"canPlayNativeMediaDuringVr")==false)
                }
                result.put("reportedIdentityAndUnknownVehicleConstructor",true)
                session.prepare(surface,"00:11:22:33:44:55",network)
                result.put("reportedIdentityNativeInitAccepted",true)
                val prepared=session.javaClass.getDeclaredField("gal").apply { isAccessible=true }.get(session)!!
                val sessionReceiver=runtime.field(prepared,"galReceiver")
                check(sessionReceiver.javaClass.name=="dev.crown.auto.UserReceiver")
                val services=runtime.type(protocol+"GalReceiver").getDeclaredField("mRegisteredServices").apply {isAccessible=true}.get(sessionReceiver) as android.util.SparseArray<*>
                check((0 until services.size()).map {services.keyAt(it)}==(if(wireless)listOf(2) else emptyList())+(3..16).toList())
                result.put("userReceiverCheckedServiceRegistration",true)
                val requestedDevice=runtime.new(protocol+"GalReceiver\$ConnectedDevice","Fixture Android phone",23)
                runtime.call(sessionReceiver,"carConnectedDevicesRequestCallback")
                runtime.call(sessionReceiver,"userSwitchRequestCallback",requestedDevice)
                check(sessionDeviceRequests.size==2 && sessionDeviceRequests[0]==("devices" to null) && sessionDeviceRequests[1].second===requestedDevice)
                result.put("userRequestsReachSessionOwner",true)
                val sensors=runtime.field(prepared,"sensors")
                val supported=sensors.javaClass.getDeclaredField("mSupportedSensors").apply { isAccessible=true }.get(sensors) as IntArray
                check(10 in supported && 13 !in supported)
                if(intent.getBooleanExtra("denyGps",false))check(supported.contentEquals(intArrayOf(10)))
                val fix=android.location.Location("gps").apply { latitude=12.345;longitude=23.456;elapsedRealtimeNanos=android.os.SystemClock.elapsedRealtimeNanos() }
                if(1 in supported)runtime.call(sensors,"reportLocation",fix)
                if(21 in supported)runtime.call(sensors,"reportGpsSatelliteData",1,true,2,intArrayOf(1,2),floatArrayOf(30f,40f),booleanArrayOf(true,false),floatArrayOf(10f,120f),floatArrayOf(20f,50f))
                result.put("supportedRealSensors",org.json.JSONArray(supported.toList())).put("gpsSensorJniLinkage",1 in supported && 21 in supported)
                val focus=session.javaClass.getDeclaredField("focus").apply { isAccessible=true }.get(session)!!
                runtime.call(focus,"enablePhoneFocus")
                check(runtime.call(focus,"canPhonePlay",3)==true && runtime.call(focus,"canPhonePlay",0)==true)
                runtime.call(focus,"setMediaEnabled",false)
                check(runtime.call(focus,"canPhonePlay",3)==false && runtime.call(focus,"canPhonePlay",0)==true && runtime.call(focus,"canPhonePlay",5)==true)
                runtime.call(focus,"setMediaEnabled",true)
                result.put("mediaFocusGatePreservesGuidance",true)
                fun privateField(name:String)=session.javaClass.getDeclaredField(name).apply { isAccessible=true }.get(session)
                val navNative=runtime.constant("com.google.android.projection.protocol.GalReceiver","NAVIGATION_FOCUS_STATE_NATIVE") as Int
                val navProjected=runtime.constant("com.google.android.projection.protocol.GalReceiver","NAVIGATION_FOCUS_STATE_PROJECTED") as Int
                val navRequest=session.javaClass.getDeclaredMethod("navigationRequest",Int::class.javaObjectType).apply { isAccessible=true }
                navRequest.invoke(session,navProjected);check(privateField("navigationUsesNative")==false)
                navRequest.invoke(session,999);check(privateField("navigationUsesNative")==false)
                navRequest.invoke(session,navNative);check(privateField("navigationUsesNative")==true)
                result.put("navigationFocusStateAndInvalidRequest",true)
                runtime.call(focus,"setCarCall",true)
                runtime.call(focus,"handleAudioFocusRequest",runtime.constant("com.google.android.projection.protocol.GalReceiver","AUDIO_FOCUS_GAIN"))
                check(listOf(0,1,3,5).all { runtime.call(focus,"canPhonePlay",it)==false })
                check(runtime.call(focus,"isCarPlayingHighPrioritySound")==true)
                runtime.call(focus,"setCarCall",false);runtime.call(focus,"setMediaEnabled",false);runtime.call(focus,"enablePhoneFocus")
                check(runtime.call(focus,"canPhonePlay",3)==false && runtime.call(focus,"canPhonePlay",0)==true && runtime.call(focus,"canPhonePlay",5)==true)
                result.put("callPriorityAndGuidanceRecovery",true)
                if(EmulatorPreview.enabled) {
                    val media=dev.crown.headunit.media.MediaRepository.get(this)
                    media.previewScenario(dev.crown.headunit.media.EmulatorMedia.Scenario.CALL)
                    runtime.call(focus,"handleAudioFocusRequest",runtime.constant("com.google.android.projection.protocol.GalReceiver","AUDIO_FOCUS_GAIN"))
                    check(runtime.call(focus,"canPhonePlay",0)==false && runtime.call(focus,"isCarPlayingHighPrioritySound")==true)
                    check(runtime.call(runtime.field(prepared,"audioSource"),"microphoneRequestCallback",true,false,false,0)==-1)
                    result.put("liveCallSupplierAndMicrophoneGate",true)
                    media.previewScenario(dev.crown.headunit.media.EmulatorMedia.Scenario.DISCONNECTED)
                    check(session.phoneAddress==null)
                    runtime.call(runtime.field(prepared,"bluetooth"),"onPairingRequest",dev.crown.headunit.media.EmulatorMedia.PHONE,4)
                    check(session.phoneAddress==dev.crown.headunit.projection.AutoDeviceAddress.identity(dev.crown.headunit.media.EmulatorMedia.PHONE))
                    check(notices.last()==dev.crown.headunit.projection.AutoPairingReadiness.SETUP)
                    media.previewScenario(dev.crown.headunit.media.EmulatorMedia.Scenario.BLUETOOTH);session.calling(false)
                    check(notices.last()==null)
                    result.put("pairingSetupNoticeAndLiveLinkClear",true)
                    runtime.call(runtime.field(prepared,"bluetooth"),"onPairingRequest",fixtureOther,4)
                    check(session.phoneAddress==null)
                    result.put("pairingCallbackOwnsPeerAndConflictsRetireIdentity",true)
                    result.put("pairingPeerScope","Direct captured-Java pairing callbacks on an initialized JNI session; no real phone identity or HFP acceptance")
                }
                val microphone=privateField("microphone")!!
                val threadField=microphone.javaClass.getDeclaredField("mAudioThread").apply { isAccessible=true }
                val thread=threadField.get(microphone)!!
                thread.javaClass.getDeclaredField("mPaused").apply { isAccessible=true }.setBoolean(thread,false)
                session.javaClass.getDeclaredMethod("pauseMicrophone").apply { isAccessible=true }.invoke(session)
                check(threadField.get(microphone)===thread && thread.javaClass.getDeclaredField("mPaused").apply { isAccessible=true }.getBoolean(thread))
                result.put("microphonePauseKeepsReusableThread",true)
                runtime.call(focus,"setCarCall",false);runtime.call(focus,"setMediaEnabled",true);runtime.call(focus,"enablePhoneFocus")
                if(network!=null) {
                    val codec=dev.crown.headunit.projection.OemAutoDiscovery(runtime)
                    val sent=mutableListOf<Int>()
                    var claims=0
                    val negotiation=dev.crown.headunit.projection.AutoWirelessNegotiation(codec,{ type,payload ->
                        val framed=dev.crown.headunit.projection.AutoDiscoveryWire.read(dev.crown.headunit.projection.AutoDiscoveryWire.frame(type,payload).inputStream())
                        check(framed.type==type && framed.payload.contentEquals(payload))
                        sent.add(type)
                    },{ claims++ })
                    negotiation.begin(0)
                    val version=runtime.call(runtime.type("com.google.android.projection.proto.WifiDiscoveryProtos\$WifiVersionResponse"),"newBuilder")!!
                    runtime.call(version,"setMajorVersion",4); runtime.call(version,"setMinorVersion",3)
                    runtime.call(version,"setVersionStatus",runtime.enum("com.google.android.projection.proto.WifiDiscoveryProtos\$MessageStatus","STATUS_SUCCESS"))
                    val versionBytes=runtime.call(runtime.call(version,"build")!!,"toByteArray") as ByteArray
                    check(codec.versionAccepted(versionBytes))
                    runtime.call(version,"setMajorVersion",5)
                    check(!codec.versionAccepted(runtime.call(runtime.call(version,"build")!!,"toByteArray") as ByteArray))
                    result.put("discoveryVersionVerified",true)
                    negotiation.receive(dev.crown.headunit.projection.AutoDiscoveryWire.Message(5,versionBytes))
                    negotiation.receive(dev.crown.headunit.projection.AutoDiscoveryWire.Message(2,byteArrayOf()))
                    negotiation.receive(dev.crown.headunit.projection.AutoDiscoveryWire.Message(1,byteArrayOf()))
                    negotiation.networkChanged(network,false,0)
                    check(sent==listOf(4,3,7,1) && claims==1)
                    val info=runtime.call(runtime.type("com.google.android.projection.proto.WifiDiscoveryProtos\$WifiInfoResponse"),"parseFrom",codec.info(network))!!
                    check(runtime.call(info,"getWifiSsid")==network.ssid && runtime.call(info,"getWifiPassword")==network.password && runtime.call(info,"getWifiBssid")==network.bssid)
                    val server=java.net.ServerSocket(0,1,java.net.InetAddress.getLoopbackAddress())
                    try {
                        peer=java.net.Socket(java.net.InetAddress.getLoopbackAddress(),server.localPort).apply { soTimeout=3000 }
                        val socket=server.accept()
                        sessionTransport=runtime.new("com.google.android.projection.transport.net.TcpTransport",socket)
                        session.startTransport(sessionTransport)
                        val observed=session.javaClass.getDeclaredField("transport").apply {isAccessible=true}.get(session)!!
                        val timeout=socket.soTimeout
                        runtime.call(observed,"onApplyTcpReadTimout",120000)
                        check(socket.soTimeout==120000 && runtime.call(observed,"onRetrieveTcpReadTimeout")==120000)
                        runtime.call(observed,"onApplyTcpReadTimout",timeout)
                        runtime.call(observed,"onApplyTcpReceiveBufferSize",4096)
                        runtime.call(observed,"onApplyTcpSendBufferSize",4096)
                        check(runtime.call(observed,"onRetrieveTcpReceiveBufferSize")==socket.receiveBufferSize)
                        check(runtime.call(observed,"onRetrieveTcpSendBufferSize")==socket.sendBufferSize)
                        result.put("observedTransportPreservesTcpConfiguration",true)
                        val count=peer!!.getInputStream().read(ByteArray(1024))
                        check(count>0) { "Native TCP receiver sent no bytes" }
                        result.put("wirelessDiscovery",true).put("wifiEndpointRegistered",true).put("nativeTcpBytes",count)
                    } finally { server.close() }
                } else {
                    sessionTransport=runtime.new("dev.crown.auto.ProbeTransport",java.util.function.Consumer<ByteArray> {})
                    session.startTransport(sessionTransport)
                }
                runtime.call(sessionReceiver,"carConnectedDevicesRequestCallback")
                val invalidSwitch=runtime.new(protocol+"GalReceiver\$ConnectedDevice","Invalid fixture",999)
                runtime.call(sessionReceiver,"userSwitchRequestCallback",invalidSwitch)
                check(switchAttempts==0)
                val validSwitch=runtime.new(protocol+"GalReceiver\$ConnectedDevice","Duplicate fixture",1)
                runtime.call(sessionReceiver,"userSwitchRequestCallback",validSwitch)
                runtime.call(sessionReceiver,"userSwitchRequestCallback",validSwitch)
                check(switchAttempts==1 && switchCompletion!=null)
                switchCompletion!!(dev.crown.headunit.projection.AutoSwitchStatus.OK)
                check(notices.last()=="Phone switch could not complete; choose the phone in Crown")
                result.put("userDeviceListAndErrorResponseJniLinkage",true).put("userRequestOverlapAndUnconfirmedTargetRejected",true)
                result.put("userResponseScope","FYT-paired fixture list and JNI list/error calls; no phone protocol receipt or real device transfer")
                intent.getStringExtra("video")?.let { video ->
                    check(ready.await(3,java.util.concurrent.TimeUnit.SECONDS)) { "Test surface was not created" }
                    val rendered=java.util.concurrent.atomic.AtomicReference(java.util.concurrent.CountDownLatch(1))
                    val failures=java.util.concurrent.CopyOnWriteArrayList<String>()
                    decoder=AutoVideoDecoder(event={ message ->
                        synchronized(events) { events.add(message) }
                    },failed=failures::add,firstRendered={ rendered.get().countDown() })
                    decoder!!.surface(surface.holder.surface)
                    val sample=File(video).readBytes()
                    // Prime codecs with output reordering depth; a lone frame can remain buffered without EOS.
                    repeat(12) { decoder!!.frame(sample,it*33333L) {} }
                    check(rendered.get().await(3,java.util.concurrent.TimeUnit.SECONDS)) { "Android Auto decoder did not render the sample" }
                    result.put("decoderRendered",true)
                    decoder!!.surface(null)
                    val hidden=java.util.concurrent.CountDownLatch(4)
                    repeat(4) { decoder!!.frame(sample,it*33333L) { hidden.countDown() } }
                    check(hidden.await(3,java.util.concurrent.TimeUnit.SECONDS)) { "Hidden frames were not acknowledged" }
                    result.put("hiddenVideoAck",true)
                    rendered.set(java.util.concurrent.CountDownLatch(1))
                    decoder!!.surface(surface.holder.surface)
                    repeat(12) { decoder!!.frame(sample,it*33333L) {} }
                    check(rendered.get().await(3,java.util.concurrent.TimeUnit.SECONDS)) { "Recreated decoder did not render" }
                    result.put("surfaceRecreatedRendered",true)
                    decoder!!.close()
                    val closed=java.util.concurrent.CountDownLatch(4)
                    repeat(4) { decoder!!.frame(sample,it*33333L) { closed.countDown() } }
                    check(closed.await(3,java.util.concurrent.TimeUnit.SECONDS)) { "Closed frames were not acknowledged" }
                    check(failures.isEmpty()) { "Normal hidden/surface/close lifecycle reported a decoder failure" }
                    result.put("closedVideoAck",true).put("normalVideoLifecycleNoFailure",true)
                    val failureReported=java.util.concurrent.CountDownLatch(1)
                    val decoderFailures=java.util.concurrent.CopyOnWriteArrayList<String>()
                    decoder=AutoVideoDecoder(event={},failed={ message -> decoderFailures.add(message); failureReported.countDown() })
                    decoder!!.surface(surface.holder.surface)
                    // AUD-only Annex B data has no picture. It must fail the render deadline,
                    // or report a codec error, instead of silently staying connected forever.
                    decoder!!.configuration(byteArrayOf(0,0,0,1,9,0x10))
                    check(failureReported.await(9,java.util.concurrent.TimeUnit.SECONDS)) { "Decoder failure was not bounded/reported" }
                    check(decoderFailures.size==1)
                    result.put("decoderFailureReported",true).put("decoderFailureReason",decoderFailures.single())
                }
                val switchFlush=intent.getBooleanExtra("switchFlush",false)
                if(switchFlush) {
                    check(!session.closeAfterResponse({error("Fixture response failure")},{error("Failed response must not retire")}))
                    val beforeRetry=sessionDeviceRequests.size
                    runtime.call(sessionReceiver,"carConnectedDevicesRequestCallback")
                    check(sessionDeviceRequests.size==beforeRetry+1)
                    check(runCatching {runtime.acquireReceiver()}.isFailure)
                    result.put("failedResponseKeepsOldSessionAndOwnership",true)
                }
                val beforeRetirement=sessionDeviceRequests.size
                if(switchFlush)check(session.closeAfterResponse({
                    runtime.call(sessionReceiver,"sendUserSwitchResponse",-8,invalidSwitch)
                },{})) else session.close()
                runtime.call(sessionReceiver,"carConnectedDevicesRequestCallback")
                runtime.call(sessionReceiver,"userSwitchRequestCallback",requestedDevice)
                check(sessionDeviceRequests.size==beforeRetirement)
                result.put("userRequestsRetiredBeforeNativeDestroy",true)
                check(dev.crown.headunit.projection.AutoIoRetirement({runtime.ioSnapshot(sessionReceiver)},
                    android.os.SystemClock::elapsedRealtime,Thread::sleep).await(true,4000)) {
                    "GAL I/O threads did not actually terminate"
                }
                result.put("galIoThreadsActuallyTerminate",true)
                if(switchFlush) {
                    val io=runtime.type(protocol+"GalReceiver").getDeclaredField("mGalio").apply {isAccessible=true}.get(sessionReceiver)
                    val stop=io.javaClass.getDeclaredField("mStopRequested").apply {isAccessible=true}.get(io) as java.util.concurrent.atomic.AtomicReference<*>
                    check((stop.get() as Enum<*>).name=="MD_BYEBYE")
                    if(intent.getBooleanExtra("wireless",false)) {
                        val socket=sessionTransport!!.javaClass.getDeclaredField("mSocket").apply {isAccessible=true}.get(sessionTransport) as java.net.Socket
                        check(socket.isClosed)
                    } else check(runtime.call(sessionTransport!!,"stoppedBecause")=="MD_BYEBYE")
                    result.put("responseBeforeMdByeByeRetirement",true)
                    result.put("switchFlushScope","Captured JNI error-response submission and MD_BYEBYE queue-flush shutdown; no authenticated phone response receipt or device transfer")
                }
                val retirementDeadline=android.os.SystemClock.elapsedRealtime()+1000
                var freshLease:Any?=null
                while(freshLease==null && android.os.SystemClock.elapsedRealtime()<retirementDeadline) {
                    freshLease=runCatching {runtime.acquireReceiver()}.getOrNull()
                    if(freshLease==null)Thread.sleep(20)
                }
                check(freshLease!=null) {"Clean native retirement did not release process ownership"}
                runtime.releaseReceiver(freshLease,true)
                result.put("cleanRetirementReleasesProcessOwnership",true)
                AutoPhoneHandoverProbe.verify(sessionContext,surface,runtime)
                result.put("phoneHandoverActorSequentialNativeSessions",true)
                AutoPhoneHandoverProbe.verify(sessionContext,surface,runtime,true)
                result.put("currentProjectionHfpRelinkKeepsNativeSessionAlive",true)
                AutoPhoneHandoverProbe.verifyIgnoredFlush(sessionContext,surface,runtime)
                result.put("competingStopRejectsFlushButReleasesVerifiedNativeOwnership",true)
                result.put("phoneHandoverActorScope","Production actor/session callbacks with synthetic FYT/discovery readiness; actual JNI OK submission, MD_BYEBYE retirement and sequential old/new GAL initialization on loopback TCP; no real Bluetooth transfer, phone identity or response receipt")
                result.put("success",true).put("receiver","installed CarLink Java/JNI").put("codedWidth",1280).put("codedHeight",720).put("heightMargin",88)
                    .put("phoneConnected",false).put("nativeStartup",true)
            } catch(e:Throwable) {
                result.put("success",false).put("error",e.toString()).put("cause",e.cause?.toString())
                android.util.Log.e("ToyotaAutoProbe","Receiver contract failed",e)
            } finally { decoder?.close(); session?.close(); peer?.close() }
            result.put("events",org.json.JSONArray(events))
            File(filesDir,"android-auto-probe.json").writeText(result.toString(2))
            android.util.Log.i("ToyotaAutoProbe",result.toString())
            runOnUiThread { finish() }
            worker.shutdown()
        }
    }
}
