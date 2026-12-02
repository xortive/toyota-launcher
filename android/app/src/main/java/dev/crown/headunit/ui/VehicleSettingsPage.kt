package dev.crown.headunit.ui

import android.graphics.Paint
import dev.crown.headunit.model.*
import dev.crown.headunit.navigation.Page

/** The vehicle amplifier tab: bass, mid and treble, balance and fade, volume and ASL. */
class VehicleSettingsPage(host:PageHost):CrownPage(host,Page.VEHICLE_SETTINGS) {
    private fun act(action:VehicleAction) { host.vehicle.act(action) }
    private val state get()=host.vehicleState
    override fun build() {
        val tones=listOf(AmpSetting.BASS,AmpSetting.MID,AmpSetting.TREBLE)
        val sound=SoundSettingsLayout(activity,surface,fonts,{
            tones.filter { state.amplifier.getValue(it).current!=null }.forEach { act(VehicleAction.SetAmplifier(it,it.neutral)) }
            listOf(AmpSetting.BALANCE,AmpSetting.FADE).filter { state.amplifier.getValue(it).current!=null }.forEach { act(VehicleAction.SetAmplifier(it,it.neutral)) }
        },{ id,value -> act(VehicleAction.SetAmplifier(AmpSetting.entries[id],value)) },{ balance,fade ->
            if(state.amplifier.getValue(AmpSetting.BALANCE).current!=balance) act(VehicleAction.SetAmplifier(AmpSetting.BALANCE,balance))
            if(state.amplifier.getValue(AmpSetting.FADE).current!=fade) act(VehicleAction.SetAmplifier(AmpSetting.FADE,fade))
        })
        renderers.add { s -> sound.update(tones.map { SoundTone(it.ordinal,if(it==AmpSetting.TREBLE) "TREB" else it.name,it.minimum,it.maximum,it.neutral,s.amplifier.getValue(it).current) },
            host.vehicle.writable,s.amplifier.getValue(AmpSetting.BALANCE).current,s.amplifier.getValue(AmpSetting.FADE).current,14) }
        label("VOLUME",180,600,324,28,24f,align=Paint.Align.CENTER)
        val writable=host.vehicle.writable
        val down=button("−",66,609,84,64,description="Lower amplifier volume") {
            if(state.amplifier.getValue(AmpSetting.VOLUME).current?.let { it<40 }==true)
                act(VehicleAction.AmplifierStep(AmpSetting.VOLUME,-1))
        }.apply { isEnabled=writable }
        val volumeBar=AmplifierVolumeBar(activity)
        surface.place(volumeBar,180,609,324,72)
        val up=button("+",534,609,84,64,description="Raise amplifier volume") { act(VehicleAction.AmplifierStep(AmpSetting.VOLUME,1)) }.apply { isEnabled=writable }
        val asl=button("ASL",668,599,208,72,indicator=true,description="Automatic Sound Levelizer") { act(VehicleAction.Asl(state.asl!=true)) }.apply { isEnabled=writable }
        button("Source level",904,599,310,72) { host.navigate(Page.SOURCE_LEVELS) }
        renderers.add { s ->
            val volume=s.amplifier.getValue(AmpSetting.VOLUME)
            volumeBar.value=volume.current
            down.actionAvailable=host.vehicle.writable && volume.current!=null && volume.current<40 && volume.adjusted(-1,AmpSetting.VOLUME)!=volume.current
            up.actionAvailable=host.vehicle.writable && volume.current!=null && volume.adjusted(1,AmpSetting.VOLUME)!=volume.current
            asl.selectedState=s.asl==true; asl.actionAvailable=host.vehicle.writable && s.asl!=null
        }
    }
}
