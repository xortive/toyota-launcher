package dev.crown.headunit

import android.app.Activity
import android.os.*
import dev.crown.headunit.projection.*
import java.io.File

/** Native-format Binder frames -> live service metadata -> actual UI observers. Emulator only. */
class CarplayMetadataProbeActivity:Activity() {
    private val main=Handler(Looper.getMainLooper())
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState);check(EmulatorPreview.enabled) {"Emulator only"}
        val stage=intent.getStringExtra("stage") ?: "track"
        val request=intent.getStringExtra("requestId") ?: error("Request id required")
        if(ProjectionService.instance==null)ProjectionService.start(this)
        var tries=0
        fun submit() {
            val service=ProjectionService.instance
            if(service==null) {
                check(++tries<40) {"Projection service did not start"}
                main.postDelayed({submit()},100);return
            }
            val dispatch=service.javaClass.getDeclaredMethod("dispatch",kotlin.jvm.functions.Function0::class.java).apply {isAccessible=true}
            val metadata=service.javaClass.getDeclaredMethod("metadata",ProjectionNowPlayingUpdate::class.java).apply {isAccessible=true}
            val clear=service.javaClass.getDeclaredMethod("clearMetadata").apply {isAccessible=true}
            fun deliver(job:()->Unit) {
                // Return to Main first so its actual observer is attached during delivery.
                finish();Handler(Looper.getMainLooper()).postDelayed({dispatch.invoke(service,job)},1000)
            }
            val listener=ProjectionListener({_,_->},typed={notice->
                if(notice is NativeProjectionNotification.NowPlaying) {
                    deliver {
                        metadata.invoke(service,notice.update)
                        File(filesDir,"carplay-metadata-stage.txt").writeText(request)
                    }
                }
            })
            if(stage=="clear") {
                deliver {clear.invoke(service);File(filesDir,"carplay-metadata-stage.txt").writeText(request)}
                return
            }
            val bundle=PersistableBundle().apply {
                when(stage) {
                    "track"->{putString("\$NowPlay.MediaItemTitle","Native frame track");putString("\$NowPlay.MediaItemArtist","Native frame artist");putString("\$NowPlay.MediaItemAlbumTitle","Native frame album");putInt("\$NowPlay.Attr.PlaybackDurationInMs",180000);putInt("\$NowPlay.PlaybackElapsedTimeInMs",65000);putInt("\$NowPlay.PlaybackStatus",1)}
                    "partial"->{putString("\$NowPlay.MediaItemTitle","Updated native track");putInt("\$NowPlay.PlaybackStatus",2)}
                    else->error("Unknown metadata stage")
                }
            }
            val data=Parcel.obtain();val reply=Parcel.obtain()
            try {
                data.writeInterfaceToken(ProjectionProtocol.LISTENER_DESCRIPTOR);data.writeInt(1);bundle.writeToParcel(data,0);data.setDataPosition(0)
                check(listener.transact((113 shl 8) or 1,data,reply,0))
            } finally {data.recycle();reply.recycle()}
        }
        submit()
    }
    override fun onDestroy() {main.removeCallbacksAndMessages(null);super.onDestroy()}
}
