package dev.crown.headunit

import android.app.Activity
import android.os.*
import dev.crown.headunit.media.*
import dev.crown.headunit.projection.*
import org.json.*
import java.io.File

/** Real Handler and production native-audio dispatch; synthetic capability/media, no hardware audio. */
class CarplayAudioStateProbeActivity:Activity() {
    private val handler=Handler(Looper.getMainLooper())
    private var audio:FytProjectionAudio?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState);check(EmulatorPreview.enabled) {"Emulator only"}
        val media=MediaRepository.get(this)
        media.freezePreviewUpdates(true);media.previewScenario(EmulatorMedia.Scenario.CARPLAY)
        val report=JSONObject().put("requestId",intent.getStringExtra("requestId"))
            .put("scope","Production CarPlay state dispatcher and real Android Handler/clock, synthetic readable mixer properties and emulator media; no native phone delivery or audible acceptance")
        val events=mutableListOf<String>()
        fun count(active:Boolean)=events.count {it=="FYT projection audio route=157 active=$active"}
        fun complete(failure:Throwable?=null) {
            audio?.close();audio=null;handler.removeCallbacksAndMessages(null);media.freezePreviewUpdates(false)
            report.put("success",failure==null).put("events",JSONArray(events))
            if(failure!=null)report.put("error",failure.stackTraceToString())
            File(filesDir,"carplay-audio-state-probe.json").writeText(report.toString(2));finish()
        }
        try {
            val writes=mutableListOf<ProjectionFirmwareWrite>()
            val status=ProjectionFirmwareStatus(writes::add)
            status.transition(ProjectionState(1,ProjectionTransport.CARPLAY_USB,ProjectionPhase.CONNECTED))
            val listener=ProjectionListener({_,_->},typed={notice->when(notice) {
                NativeProjectionNotification.NowPlayingReady->status.nowPlayingReady()
                is NativeProjectionNotification.NowPlaying->notice.update.playbackStatus?.let(status::playback)
                is NativeProjectionNotification.Audio->status.audio(notice.state)
                else->Unit
            }})
            fun frame(code:Int,body:(Parcel)->Unit) {
                val request=Parcel.obtain();val reply=Parcel.obtain()
                try {request.writeInterfaceToken(ProjectionProtocol.LISTENER_DESCRIPTOR);body(request);request.setDataPosition(0)
                    check(listener.transact((code shl 8) or 1,request,reply,0))
                } finally {request.recycle();reply.recycle()}
            }
            fun audioFrame(value:Int)=frame(110) {parcel->parcel.writeInt(1);PersistableBundle().apply {putInt("\$CarPlay.AudioState",value)}.writeToParcel(parcel,0)}
            audioFrame(2049);frame(113) {it.writeInt(2)}
            frame(113) {parcel->parcel.writeInt(1);PersistableBundle().apply {putInt("\$NowPlay.PlaybackStatus",2)}.writeToParcel(parcel,0)}
            val before=writes.toList();audioFrame(2049);check(before==writes)
            check(writes.filterIsInstance<ProjectionFirmwareWrite.Property>().last {it.name==ProjectionFirmwareStatus.CARPLAY_MEDIA}.value=="false")
            report.put("readyMetadataOwnershipThroughRealBinderFrames",true)
            audio=FytProjectionAudio(this,events::add,readMixerProperty={key->if(key=="ro.board.platform")"ums512" else "0"})
            audio!!.sourceChanged();audio!!.carplayAudio(2049)
            check(count(true)==0 && !audio!!.snapshot.navigationRoute)
            report.put("playbackOnDoesNotEnableMixing",true)
            audio!!.carplayAudio(1);audio!!.carplayAudio(1);check(count(true)==2)
            audio!!.carplayAudio(2049);audio!!.carplayAudio(0)
            handler.postDelayed({audio?.carplayAudio(2049)},1000)
            handler.postDelayed({
                try {
                    check(count(false)==1 && count(true)==2 && !audio!!.snapshot.navigationRoute)
                    check(ProjectionFocusPlan.from(audio!!.snapshot,true,false,true).music)
                    report.put("playbackOnCannotHoldStoppedAudioBeyondGrace",true)
                    audio!!.carplayAudio(1);audio!!.carplayAudio(2048)
                    check(audio!!.snapshot.navigationRoute);report.put("playbackOffDoesNotStopNativeAudio",true)
                    audio!!.carplayAudio(0)
                    handler.postDelayed({
                        try {check(count(false)==2 && count(true)==3);report.put("nativeAudioOffReleasesWithRealTimer",true);complete()}
                        catch(failure:Throwable) {complete(failure)}
                    },4500)
                } catch(failure:Throwable) {complete(failure)}
            },4500)
        } catch(failure:Throwable) {complete(failure)}
    }
    override fun onDestroy() {audio?.close();audio=null;handler.removeCallbacksAndMessages(null);super.onDestroy()}
}
