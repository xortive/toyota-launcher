package dev.crown.headunit.projection

import android.Manifest
import android.annotation.SuppressLint
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.os.*

/** Actual headunit GPS. Main registers/removes listeners; the session worker delivers GAL data. */
@Suppress("DEPRECATION")
@SuppressLint("MissingPermission") // Permission/provider are rechecked at registration and on every callback.
class AutoGpsFeed(private val context:Context,private val dispatch:(()->Unit)->Unit,
    private val location:(Location)->Unit,private val satellites:(AutoGpsSatellites)->Unit,
    private val unavailable:()->Unit):AutoCloseable {
    private val main=Handler(Looper.getMainLooper())
    private val manager=runCatching { context.getSystemService(LocationManager::class.java) }.getOrNull()
    @Volatile private var closed=false
    @Volatile private var registered=false
    @Volatile private var epoch=0L
    private var foregroundOwned=false
    private var started=false
    private var receiverRegistered=false
    private var advertisedGps=false
    private var reportedUnavailable=false
    private fun permission()=runCatching { context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
    private fun enabled()=runCatching { manager?.isProviderEnabled(LocationManager.GPS_PROVIDER)==true }.getOrDefault(false)
    fun supportedSensors():IntArray=AutoGpsData.supported(permission(),enabled()).also { advertisedGps=1 in it }
    private fun available()=!closed && permission() && enabled()
    private fun missing() {
        if(!reportedUnavailable) {
            reportedUnavailable=true; val generation=epoch
            dispatch { if(!closed && generation==epoch && reportedUnavailable)unavailable() }
        }
    }
    private val listener=object:LocationListener {
        override fun onLocationChanged(value:Location) {
            if(!available()) { if(!closed)stopRegistration(); return }
            if(!registered)return
            val copy=sanitize(value) ?: return
            val generation=epoch
            dispatch { if(generation==epoch && registered && available() && sanitize(copy)!=null)location(copy) }
        }
        override fun onProviderDisabled(provider:String) { if(provider==LocationManager.GPS_PROVIDER)stopRegistration() }
        override fun onProviderEnabled(provider:String) { if(provider==LocationManager.GPS_PROVIDER)register() }
        override fun onStatusChanged(provider:String,status:Int,extras:Bundle?) {}
    }
    private val gpsListener=GpsStatus.Listener { event ->
        if(event==GpsStatus.GPS_EVENT_SATELLITE_STATUS && registered && available()) {
            runCatching {
                val status=manager?.getGpsStatus(null) ?: return@runCatching
                val batch=AutoGpsSatellites.from(status.satellites.asSequence().map {
                    AutoGpsSatellite(it.prn,it.snr,it.usedInFix(),it.azimuth,it.elevation)
                })
                val generation=epoch; val captured=SystemClock.elapsedRealtimeNanos()
                dispatch { if(generation==epoch && registered && available() && SystemClock.elapsedRealtimeNanos()-captured in 0..10_000_000_000L)satellites(batch) }
            }.onFailure { stopRegistration() }
        } else if(!available() && !closed)stopRegistration()
    }
    private val providers=object:BroadcastReceiver() {
        override fun onReceive(context:Context,intent:Intent) { if(available())register() else stopRegistration() }
    }
    private fun sanitize(value:Location):Location? {
        if(value.provider!=LocationManager.GPS_PROVIDER || !AutoGpsData.fix(value.latitude,value.longitude,value.elapsedRealtimeNanos,SystemClock.elapsedRealtimeNanos(),value.isFromMockProvider))return null
        return Location(value).apply {
            if(hasAccuracy() && (!accuracy.isFinite() || accuracy<0 || accuracy.toDouble()*1000>Int.MAX_VALUE))removeAccuracy()
            if(hasAltitude() && (!altitude.isFinite() || altitude*100 !in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()))removeAltitude()
            if(hasSpeed() && (!speed.isFinite() || speed<0 || speed.toDouble()*1000>Int.MAX_VALUE))removeSpeed()
            if(hasBearing() && (!bearing.isFinite() || bearing<0 || bearing>=360))removeBearing()
        }
    }
    fun start() {
        main.post {
            if(closed || started)return@post
            started=true
            if(!advertisedGps) { missing(); return@post }
            val filter=IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION)
            runCatching {
                if(Build.VERSION.SDK_INT>=33)context.registerReceiver(providers,filter,Context.RECEIVER_NOT_EXPORTED)
                else @Suppress("UnspecifiedRegisterReceiverFlag") context.registerReceiver(providers,filter)
            }.onFailure { missing(); return@post }
            receiverRegistered=true
            register()
        }
    }
    private fun register() {
        if(closed || registered || !started || !advertisedGps)return
        if(!available()) { missing(); return }
        if(!foregroundOwned && context is ProjectionService) {
            if(!context.acquireGpsForeground(this)) { missing(); return }
            foregroundOwned=true
        }
        runCatching {
            epoch++
            manager!!.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000L,0f,listener,Looper.getMainLooper())
            registered=true; reportedUnavailable=false
            if(!manager.addGpsStatusListener(gpsListener))missing()
        }.onFailure { stopRegistration() }
    }
    private fun stopRegistration() {
        epoch++
        registered=false
        runCatching { manager?.removeUpdates(listener) }
        runCatching { manager?.removeGpsStatusListener(gpsListener) }
        if(!closed)missing()
    }
    override fun close() {
        closed=true; epoch++
        main.post {
            stopRegistration()
            if(receiverRegistered) { runCatching { context.unregisterReceiver(providers) }; receiverRegistered=false }
            if(foregroundOwned && context is ProjectionService) { context.releaseGpsForeground(this); foregroundOwned=false }
        }
    }
}
