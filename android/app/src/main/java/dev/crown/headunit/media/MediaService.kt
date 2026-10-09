package dev.crown.headunit.media

import android.app.*
import android.content.*
import dev.crown.headunit.MainActivity
import dev.crown.headunit.R

class MediaService:Service() {
    private var volume:dev.crown.headunit.headunit.VolumeOverlay?=null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("media","Radio and Bluetooth",NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        startForeground(19,Notification.Builder(this,"media").setSmallIcon(R.drawable.climate_smartphone)
            .setContentTitle("Crown radio and Bluetooth").setContentText("Vehicle audio controls are available").setContentIntent(open).setOngoing(true).build())
        MediaRepository.get(this)
        volume=dev.crown.headunit.headunit.VolumeOverlay(this)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int { volume?.refresh(); return START_STICKY }
    override fun onDestroy() { volume?.close(); super.onDestroy() }
    override fun onBind(intent:Intent?)=null
    companion object { fun start(context:Context) { context.startForegroundService(Intent(context,MediaService::class.java)) } }
}
