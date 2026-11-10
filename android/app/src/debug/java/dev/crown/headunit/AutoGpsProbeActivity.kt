package dev.crown.headunit

import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.os.*
import android.widget.TextView
import dev.crown.headunit.projection.*
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import org.json.JSONObject

/** Framework registration and synthetic callback checks only; no location values are written. */
@android.annotation.SuppressLint("Range") // Deliberately malformed optional fields exercise the collector's validation.
class AutoGpsProbeActivity:Activity() {
    private var feed:AutoGpsFeed?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState);check(EmulatorPreview.enabled)
        setContentView(TextView(this).apply { text="Synthetic Android Auto GPS collector check" })
        ProjectionService.start(this)
        val queue=ConcurrentLinkedQueue<()->Unit>();val fixes=mutableListOf<Location>()
        val result=JSONObject().put("scope","Actual emulator GPS registration and synthetic listener callbacks; no physical fixes or phone delivery")
        fun drain() { while(true)(queue.poll() ?: break).invoke() }
        val gps=AutoGpsFeed(this,{ queue.add(it) },{ fixes.add(it) },{}, {})
        feed=gps
        result.put("supportedSensors",org.json.JSONArray(gps.supportedSensors().toList()))
        check(1 in gps.supportedSensors()) { "Enable emulator GPS and grant precise location first" }
        gps.start()
        val handler=Handler(mainLooper)
        handler.postDelayed({
            try {
                val service=ProjectionService.instance ?: error("Projection foreground service unavailable")
                val firstOwner=Any();val otherOwner=Any()
                check(service.acquireGpsForeground(firstOwner));check(!service.acquireGpsForeground(otherOwner))
                if(Build.VERSION.SDK_INT>=29)check(service.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION!=0)
                service.releaseGpsForeground(otherOwner)
                if(Build.VERSION.SDK_INT>=29)check(service.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION!=0)
                service.releaseGpsForeground(firstOwner)
                if(Build.VERSION.SDK_INT>=29)check(service.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION==0)
                result.put("foregroundTypeAndOwnerLease",true)
                fun field(name:String)=gps.javaClass.getDeclaredField(name).apply { isAccessible=true }.get(gps)
                fun method(name:String)=gps.javaClass.getDeclaredMethod(name).apply { isAccessible=true }.invoke(gps)
                check(field("registered")==true);result.put("platformRegistered",true)
                val callback=field("listener") as LocationListener
                fun fixture()=Location("gps").apply {
                    latitude=12.345;longitude=23.456;elapsedRealtimeNanos=SystemClock.elapsedRealtimeNanos()
                    accuracy=Float.NaN;altitude=Double.POSITIVE_INFINITY;speed=-1f;bearing=Float.NaN
                }
                val first=fixture();callback.onLocationChanged(first);first.latitude=-12.345;drain()
                val delivered=fixes.single { it.latitude==12.345 }
                check(!delivered.hasAccuracy() && !delivered.hasAltitude() && !delivered.hasSpeed() && !delivered.hasBearing())
                result.put("copiedFixAndInvalidOptionalFieldsRemoved",true)
                val count=fixes.count { it.latitude==12.345 }
                callback.onLocationChanged(fixture().apply { elapsedRealtimeNanos=SystemClock.elapsedRealtimeNanos()-11_000_000_000L });drain()
                check(fixes.count { it.latitude==12.345 }==count);result.put("staleFixRejected",true)
                callback.onLocationChanged(fixture());method("stopRegistration");method("register");drain()
                check(fixes.count { it.latitude==12.345 }==count);result.put("oldRegistrationQueueRejected",true)
                callback.onLocationChanged(fixture());gps.close();drain()
                check(fixes.count { it.latitude==12.345 }==count);result.put("closedQueueRejected",true)
                handler.postDelayed({
                    try {
                        check(field("registered")==false && field("receiverRegistered")==false)
                        result.put("listenersAndReceiverRemoved",true)
                        val denied=object:ContextWrapper(this) {
                            override fun checkSelfPermission(permission:String)=if(permission==android.Manifest.permission.ACCESS_FINE_LOCATION)PackageManager.PERMISSION_DENIED else super.checkSelfPermission(permission)
                        }
                        var missing=0
                        val noGps=AutoGpsFeed(denied,{ queue.add(it) },{ error("Denied location delivered") },{ error("Denied satellites delivered") },{ missing++ })
                        check(noGps.supportedSensors().contentEquals(intArrayOf(10)));noGps.start()
                        handler.postDelayed({
                            drain();check(missing==1);noGps.close()
                            result.put("deniedPermissionDoesNotRegisterOrAdvertiseGps",true).put("success",true)
                            File(filesDir,"auto-gps-probe.json").writeText(result.toString(2))
                        },100)
                    } catch(failure:Throwable) { result.put("success",false).put("errorType",failure.javaClass.simpleName);File(filesDir,"auto-gps-probe.json").writeText(result.toString(2)) }
                },100)
            } catch(failure:Throwable) {
                gps.close();result.put("success",false).put("errorType",failure.javaClass.simpleName)
                File(filesDir,"auto-gps-probe.json").writeText(result.toString(2))
            }
        },500)
    }
    override fun onDestroy() { feed?.close();super.onDestroy() }
}
