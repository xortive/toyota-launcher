package dev.crown.headunit.projection

import android.os.Handler
import android.view.SurfaceView
import java.lang.reflect.Array as ReflectArray
import java.util.function.BiConsumer

/** Captured GalIntegration.init service setup, with the callback receiver constructed before any providers. */
object AutoReceiverBootstrap {
    data class Configuration(val surface:SurfaceView,val handler:Handler,val car:Any,val credentials:List<String>,
        val app:Any,val audioFocus:Any,val icons:Any,val bye:Any,val deviceRequests:BiConsumer<String,Any?>,
        val video:Any,val audioListeners:Any,val microphone:Any,val bluetoothListener:Any,
        val cluster:Any,val focus:Any,val sensors:IntArray,val bluetoothAddress:String,
        val wifi:Any?=null,val bssid:String?=null)

    fun initialize(r:OemAutoRuntime,g:Any,c:Configuration) {
        val protocol="com.google.android.projection.protocol."
        val proto="com.google.android.projection.proto.Protos\$"
        val sink="com.google.android.projection.sink."
        check(g.javaClass.getField("galReceiver").get(g)==null) { "Receiver already initialized" }
        check(c.credentials.size==3 && ReflectArray.getLength(c.audioListeners)==3) { "Unsupported receiver configuration" }
        check((c.wifi==null)==(c.bssid==null)) { "Incomplete receiver Wi-Fi configuration" }
        val receiver=r.new("dev.crown.auto.UserReceiver",c.app,c.audioFocus,c.icons,c.bye,c.handler,c.car,
            c.credentials[0],c.credentials[1],c.credentials[2],c.deviceRequests)
        // Session.close owns the receiver immediately, including a later provider/configuration failure.
        r.setField(g,"galReceiver",receiver)
        r.setField(g,"mSurfaceView",c.surface)
        fun register(id:Int,provider:Any) { check(r.call(receiver,"registerCarService",id,provider)==true) { "Android Auto service $id registration failed" } }
        fun provider(field:String,type:String,vararg args:Any?):Any = r.new(protocol+type,*args).also { r.setField(g,field,it) }
        fun enums(type:String,vararg values:String):Any = ReflectArray.newInstance(r.type(proto+type),values.size).also { array ->
            values.forEachIndexed { index,value -> ReflectArray.set(array,index,r.enum(proto+type,value)) }
        }
        val input=provider("mainDisplayInputSource","InputSource",r.new(sink+"GalIntegration\$DefaultInputInjector",g,0))
        val sensors=provider("sensors","SensorSource",c.sensors,256,
            enums("FuelType","FUEL_TYPE_UNLEADED","FUEL_TYPE_ELECTRIC"),
            enums("EvConnectorType","EV_CONNECTOR_TYPE_CHADEMO","EV_CONNECTOR_TYPE_J1772"))
        val video=provider("mainDisplayVideoSink","VideoSink",c.video,true,0)
        @Suppress("UNCHECKED_CAST")
        val displays=r.field(g,"displayIdDisplayMap") as MutableMap<Int,Any>
        check(displays.isEmpty()) { "Unsupported preconfigured receiver displays" }
        displays[0]=r.new(sink+"GalIntegration\$Display",r.enum(proto+"DisplayType","DISPLAY_TYPE_MAIN"),video,input,0)
        val serviceIds=g.javaClass.getDeclaredField("nextDisplayServiceId").apply {isAccessible=true}.get(g) as java.util.concurrent.atomic.AtomicInteger
        check(serviceIds.get()==15) { "Unsupported initial display service IDs" }
        register(serviceIds.getAndIncrement(),video);register(serviceIds.getAndIncrement(),input)
        val audio=ReflectArray.newInstance(r.type(protocol+"AudioSink"),3)
        for(index in 0..2)ReflectArray.set(audio,index,r.new(protocol+"AudioSink",ReflectArray.get(c.audioListeners,index)))
        r.setField(g,"audioSinks",audio)
        val mic=provider("audioSource","AudioSource",r.enum(proto+"MediaCodecType","MEDIA_CODEC_AUDIO_PCM"),c.microphone)
        val bluetooth=provider("bluetooth","BluetoothEndpoint",c.bluetoothListener,c.bluetoothAddress,intArrayOf())
        val navigation=provider("navigationStatus","NavigationStatus",c.cluster,500,r.enum(proto+"NavigationStatusService\$InstrumentClusterType","IMAGE"),480,480,16)
        val playback=provider("mediaPlaybackStatus","MediaPlaybackStatus",c.cluster)
        val browser=provider("mediaBrowse","MediaBrowser",c.cluster)
        val phone=provider("phoneStatus","PhoneStatus",c.cluster)
        val verification=provider("galVerificationVendorExtension","GalVerificationVendorExtension",sensors,video,input,c.surface,c.focus)
        val echo=provider("echoVendorExtension","EchoVendorExtension")
        register(3,sensors);register(8,bluetooth)
        for(index in 0..2)register(4+index,requireNotNull(ReflectArray.get(audio,index)))
        register(7,mic);register(9,navigation);register(10,playback);register(11,browser);register(12,phone)
        if(c.bssid!=null)register(2,provider("wifiProjEndpoint","WifiProjectionEndpoint",c.bssid,c.wifi))
        // Crown currently supplies no Radio implementation, as in its previous captured initializer.
        register(13,verification);register(14,echo)
    }
}
