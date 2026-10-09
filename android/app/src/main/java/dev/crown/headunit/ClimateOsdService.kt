package dev.crown.headunit

import android.app.*
import android.content.*
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import dev.crown.headunit.data.FytVehicleSource
import dev.crown.headunit.data.FytPhoneSource
import dev.crown.headunit.model.*
import dev.crown.headunit.ui.ClimateStripView
import dev.crown.headunit.ui.PhoneOsdView

/** Continuous HVAC feedback; vehicle writes follow explicit popup button taps. */
class ClimateOsdService : Service() {
    private val main=Handler(Looper.getMainLooper())
    private val detector=ClimateChangeDetector()
    private lateinit var source:FytVehicleSource
    private lateinit var window:WindowManager
    private lateinit var view:ClimateStripView
    private var phone:FytPhoneSource?=null
    private lateinit var phoneView:PhoneOsdView
    private var phoneAttached=false
    private var attached=false
    private var ready=false
    private var latest=VehicleState()
    private var touching=false
    private val hide=Runnable { hidePopup() }
    private val settle=Runnable {
        detector.baseline(latest); ready=true
        configureStockPopup()
    }
    override fun onCreate() {
        super.onCreate(); instance=this
        val notifications=getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("climate-osd","Climate popup",NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        startForeground(17,Notification.Builder(this,"climate-osd").setSmallIcon(R.drawable.climate_climate)
            .setContentTitle("Crown climate").setContentText("Climate popup is active").setContentIntent(open).setOngoing(true).build())
        window=getSystemService(WindowManager::class.java)
        view=ClimateStripView(this,{ action -> source.act(action) },{
            hidePopup(); startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },interacting={ active ->
            touching=active; main.removeCallbacks(hide)
            if(!active) main.postDelayed(hide,8000)
        },resized={ expanded ->
            if(attached) {
                val params=view.layoutParams as WindowManager.LayoutParams
                params.height=(params.width*(if(expanded) 176f else 88f)/1280f).toInt()
                window.updateViewLayout(view,params)
            }
        })
        source=FytVehicleSource(this,FytFeedback(),{ next ->
            latest=next
            view.update(next,source.writable,source.airflowWritable)
            val changed=detector.changed(next)
            if(ready && changed && !appVisible && enabled(this)) schedulePopup()
        },{ message ->
            if(!message.startsWith("FYT connected")) {
                ready=false; detector.reset(); main.removeCallbacks(settle); hidePopup()
            }
        },{ code,values ->
            if(code==1001 && values?.firstOrNull() in listOf(0,1)) {
                val prefs=getSharedPreferences("climate-osd",MODE_PRIVATE)
                if(!prefs.contains("original-stock-popup")) prefs.edit().putBoolean("original-stock-popup",values!![0]==1).apply()
                Log.d("CrownOsd","Stock popup enabled=${values!![0]}")
            }
        },{
            // Let the initial callback batch settle; connecting never summons an OSD.
            main.removeCallbacks(settle); main.postDelayed(settle,500)
        })
        source.start()
        phoneView=PhoneOsdView(this) { phone?.act(it) }
        configurePhone()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(ready) configureStockPopup()
        configurePhone()
        return START_STICKY
    }
    private fun configureStockPopup() {
        if(enabled(this) && Settings.canDrawOverlays(this)) {
            // Verified in installed i0.gt -> ft.B -> ft.C: writes popup preference, not HVAC.
            source.setStockClimatePopupEnabled(false)
        } else {
            hidePopup()
            source.setStockClimatePopupEnabled(getSharedPreferences("climate-osd",MODE_PRIVATE).getBoolean("original-stock-popup",true))
            if(!phoneEnabled(this) || !Settings.canDrawOverlays(this)) main.postDelayed({ stopSelf() },500)
        }
    }
    private fun configurePhone() {
        if(phoneEnabled(this) && Settings.canDrawOverlays(this)) {
            if(phone==null) phone=FytPhoneSource(this) { state ->
                phoneView.update(state)
                if(state.active && !phoneAttached) {
                    val width=resources.displayMetrics.widthPixels-66
                    val params=WindowManager.LayoutParams(width,(width*164f/1214f).toInt(),WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT)
                    params.gravity=Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; params.y=33; params.setTitle("Crown phone OSD")
                    try { window.addView(phoneView,params); phoneAttached=true; moveClimatePopup() }
                    catch(e:RuntimeException) { Log.e("CrownPhone","Cannot display phone popup",e); phone?.close(); phone=null }
                } else if(!state.active && phoneAttached) {
                    window.removeView(phoneView); phoneAttached=false; moveClimatePopup()
                }
            }.also { it.start() }
        } else {
            phone?.close(); phone=null
            if(phoneAttached) { window.removeView(phoneView); phoneAttached=false; moveClimatePopup() }
        }
    }
    private fun moveClimatePopup() {
        if(attached) {
            val params=view.layoutParams as WindowManager.LayoutParams
            params.y=if(phoneAttached) phoneView.height+49 else 0
            window.updateViewLayout(view,params)
        }
    }
    private val show=Runnable {
        if(!ready || appVisible || !enabled(this) || !Settings.canDrawOverlays(this)) return@Runnable
        view.update(latest,source.writable,source.airflowWritable)
        if(!attached) {
            val width=resources.displayMetrics.widthPixels
            val height=(width*88f/1280f).toInt()
            val params=WindowManager.LayoutParams(width,height,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT)
            params.gravity=Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; params.y=if(phoneAttached) phoneView.height+49 else 0
            params.setTitle("Crown climate OSD")
            try { window.addView(view,params); attached=true } catch(e:RuntimeException) {
                Log.e("CrownOsd","Cannot display climate overlay",e)
                source.setStockClimatePopupEnabled(getSharedPreferences("climate-osd",MODE_PRIVATE).getBoolean("original-stock-popup",true))
                return@Runnable
            }
        }
        Log.d("CrownOsd","Shown: passenger=${latest.passenger.label()} driver=${latest.driver.label()} fan=${latest.fan}")
        main.removeCallbacks(hide); if(!touching) main.postDelayed(hide,8000)
    }
    private fun schedulePopup() { main.removeCallbacks(show); main.postDelayed(show,80) }
    private fun hidePopup() {
        main.removeCallbacks(show); main.removeCallbacks(hide)
        if(attached) { view.collapseControls(); window.removeView(view); attached=false; Log.d("CrownOsd","Hidden") }
    }
    override fun onDestroy() {
        main.removeCallbacksAndMessages(null); hidePopup(); source.close(); phone?.close()
        if(phoneAttached) window.removeView(phoneView)
        instance=null
        super.onDestroy()
    }
    override fun onBind(intent:Intent?)=null
    companion object {
        private var instance:ClimateOsdService?=null
        private var appVisible=false
        fun enabled(context:Context)=context.getSharedPreferences("climate-osd",MODE_PRIVATE).getBoolean("enabled",true)
        fun phoneEnabled(context:Context)=context.getSharedPreferences("climate-osd",MODE_PRIVATE).getBoolean("phone-enabled",true)
        fun setPhoneEnabled(context:Context,value:Boolean) {
            context.getSharedPreferences("climate-osd",MODE_PRIVATE).edit().putBoolean("phone-enabled",value).apply(); start(context)
        }
        fun setAppVisible(visible:Boolean) { appVisible=visible; if(visible) instance?.hidePopup() }
        fun start(context:Context) { context.startForegroundService(Intent(context,ClimateOsdService::class.java)) }
        fun setEnabled(context:Context,value:Boolean) {
            context.getSharedPreferences("climate-osd",MODE_PRIVATE).edit().putBoolean("enabled",value).apply()
            start(context)
        }
    }
}

class ClimateBootReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action==Intent.ACTION_BOOT_COMPLETED) dev.crown.headunit.media.MediaService.start(context)
        if(intent.action==Intent.ACTION_BOOT_COMPLETED && dev.crown.headunit.projection.ProjectionService.stockDisabled(context)) dev.crown.headunit.projection.ProjectionService.start(context,boot=true)
        if(intent.action==Intent.ACTION_BOOT_COMPLETED && (ClimateOsdService.enabled(context) || ClimateOsdService.phoneEnabled(context)) && Settings.canDrawOverlays(context)) ClimateOsdService.start(context)
    }
}
