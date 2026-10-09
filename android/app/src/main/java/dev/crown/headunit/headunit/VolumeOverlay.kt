package dev.crown.headunit.headunit

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import dev.crown.headunit.ui.VolumeOsdView

/** Owns the replacement only while permitted and enabled. Initial/reconnect state never pops up. */
class VolumeOverlay(private val context:Context) {
    private val main=Handler(Looper.getMainLooper())
    private val hardware=HeadunitRepository.get(context)
    private val window=context.getSystemService(WindowManager::class.java)
    private val detector=VolumeChanges()
    private var attached=false
    private var baseline=false
    private var connected=false
    private val view=VolumeOsdView(context,{ hardware.volumeStep(it); show() },{hardware.mute();show()})
    private val hide=Runnable { dismiss() }
    private val settle=Runnable { detector.baseline(hardware.sound); baseline=hardware.sound.connected }
    private val observer:()->Unit={
        if(connected!=hardware.sound.connected) {
            connected=hardware.sound.connected; baseline=false; main.removeCallbacks(settle); dismiss()
            if(connected)main.postDelayed(settle,750)
        }
        view.update(hardware.sound)
        if(baseline && detector.changed(hardware.sound))show()
    }
    private val event:(Int)->Unit={ code ->
        // OEM emits 25=1 before showing its popup. Hide is UI-only, with no volume/mute write.
        if(code==25 && baseline && hardware.sound.values[25]==1 && allowed())show()
    }
    init { hardware.observe(observer); hardware.observeEvents(event) }
    private fun allowed()=enabled(context) && Settings.canDrawOverlays(context)
    private fun show() {
        if(!allowed() || hardware.sound.volume==null)return
        view.update(hardware.sound)
        if(!attached) {
            val width=(context.resources.displayMetrics.widthPixels*1008f/1280f).toInt()
            val params=WindowManager.LayoutParams(width,(width*136f/1008f).toInt(),WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT)
            params.gravity=Gravity.TOP or Gravity.CENTER_HORIZONTAL; params.y=(context.resources.displayMetrics.heightPixels*108f/720f).toInt()
            params.setTitle("Crown volume OSD")
            try { window.addView(view,params); attached=true }
            catch(e:RuntimeException) { android.util.Log.e("CrownVolume","Cannot display volume popup",e); return }
        }
        hardware.hideStockVolume()
        main.removeCallbacks(hide); main.postDelayed(hide,3000)
    }
    fun refresh() { if(!allowed())dismiss() }
    private fun dismiss() { main.removeCallbacks(hide); if(attached) { window.removeView(view); attached=false } }
    fun close() { main.removeCallbacksAndMessages(null); dismiss(); hardware.unobserve(observer); hardware.unobserveEvents(event) }
    companion object {
        fun enabled(context:Context)=context.getSharedPreferences("headunit",Context.MODE_PRIVATE).getBoolean("volume-popup",true)
        fun setEnabled(context:Context,value:Boolean) {
            context.getSharedPreferences("headunit",Context.MODE_PRIVATE).edit().putBoolean("volume-popup",value).apply()
            dev.crown.headunit.media.MediaService.start(context)
        }
    }
}
