package dev.crown.headunit.ui

import android.content.Context
import dev.crown.headunit.headunit.DspEffects
import dev.crown.headunit.headunit.DspEq
import dev.crown.headunit.headunit.HeadunitRepository

/**
 * Headunit DSP action screens. Every task carries the DSP [revision] it was opened at; the revision
 * changes when the DSP chip, profile or preset changes, and a stale task is refused.
 */
sealed class DspTask(override val action:String):Task {
    abstract val revision:Long
    /** The saved form: the revision, then [values]. */
    protected fun encode(vararg values:Int)=listOf(revision.toString())+values.map { it.toString() }
    /** Choose one of the editable EQ [bands]. */
    data class EqBand(override val revision:Long,val bands:List<Int>):DspTask("eq-band") {
        override val args get()=encode(*bands.toIntArray())
    }
    /** Choose the center frequency or Q of one [band]. */
    data class EqDetail(override val revision:Long,val band:Int):DspTask("eq-detail") {
        override val args get()=encode(band)
        enum class Setting { FREQUENCY, Q }
        companion object {
            /** The setting at option [index]; the frequency option is listed first when [frequencyAvailable]. */
            fun setting(index:Int,frequencyAvailable:Boolean)=(if(frequencyAvailable) Setting.entries else listOf(Setting.Q)).getOrNull(index)
        }
    }
    /** Choose one of [frequencies] in Hz as the center of [band]. */
    data class EqFrequency(override val revision:Long,val band:Int,val frequencies:List<Int>):DspTask("eq-frequency") {
        override val args get()=encode(band,*frequencies.toIntArray())
    }
    data class EqQ(override val revision:Long,val band:Int):DspTask("eq-q") {
        override val args get()=encode(band)
    }
    /** Choose which custom preset of [slots] to overwrite. */
    data class EqSaveSlot(override val revision:Long,val slots:List<Int>):DspTask("eq-save-slot") {
        override val args get()=encode(*slots.toIntArray())
    }
    data class EqSave(override val revision:Long,val slot:Int):DspTask("eq-save") {
        override val args get()=encode(slot)
    }
    data class EqReset(override val revision:Long):DspTask("eq-reset") {
        override val args get()=encode()
    }
    /** Choose one of the sound preset [slots]. */
    data class SoundPreset(override val revision:Long,val slots:List<Int>):DspTask("sound-preset") {
        override val args get()=encode(*slots.toIntArray())
    }
    /** Choose the filter type of filter [face]; options follow [DspEffects.filterTypeNames]. */
    data class FilterType(override val revision:Long,val face:Int):DspTask("dsp-filter-type") {
        override val args get()=encode(face)
        companion object { fun type(index:Int)=DspEffects.filterTypeNames.keys.elementAtOrNull(index) }
    }
    /** Restore one group of DSP defaults; [kind] is the FYT reset group. */
    data class Reset(override val revision:Long,val kind:Int):DspTask("dsp-reset") {
        override val args get()=encode(kind)
    }
    companion object {
        fun decode(action:String,args:List<String>):DspTask?{
            val revision=args.firstOrNull()?.toLongOrNull() ?: return null
            val values=args.ints(1) ?: return null
            return when(action) {
                "eq-band"->EqBand(revision,values)
                "eq-detail"->values.singleOrNull()?.let { EqDetail(revision,it) }
                "eq-frequency"->values.firstOrNull()?.let { EqFrequency(revision,it,values.drop(1)) }
                "eq-q"->values.singleOrNull()?.let { EqQ(revision,it) }
                "eq-save-slot"->EqSaveSlot(revision,values)
                "eq-save"->values.singleOrNull()?.let { EqSave(revision,it) }
                "eq-reset"->if(values.isEmpty()) EqReset(revision) else null
                "sound-preset"->SoundPreset(revision,values)
                "dsp-filter-type"->values.singleOrNull()?.let { FilterType(revision,it) }
                "dsp-reset"->values.singleOrNull()?.let { Reset(revision,it) }
                else->null
            }
        }
        /** Whether [action] names a DSP task, so a malformed one is still refused as stale. */
        fun owns(action:String)=action.startsWith("eq-") || action.startsWith("dsp-") || action=="sound-preset"
    }
}

class DspTasks(private val context:Context):TaskHandler {
    private val hardware=HeadunitRepository.get(context)
    override fun submit(screen:ActionScreen,index:Int,value:String):TaskResult? {
        if(!DspTask.owns(screen.action)) return null
        val task=DspTask.decode(screen.action,screen.args)
        if(task==null || task.revision!=hardware.dspRevision) return TaskResult.Error("DSP changed; select the setting again")
        val sound=hardware.sound
        when(task) {
            is DspTask.SoundPreset->{
                val slot=task.slots.getOrNull(index) ?: return TaskResult.Error("Select a preset")
                if(!hardware.audio(2,slot)) return TaskResult.Error("DSP preset unavailable")
            }
            is DspTask.EqBand->{
                val band=task.bands.getOrNull(index) ?: return TaskResult.Error("Select a band")
                if(!DspEq.editable(sound,band)) return TaskResult.Error("Band feedback unavailable")
                val options=(if(DspEq.frequencies(sound,band).isNotEmpty()) listOf("Center frequency · ${sound.frequencies[band]} Hz") else emptyList())+"Q · ${sound.q[band]!!/10.0}"
                return TaskResult.Open(DspTask.EqDetail(hardware.dspRevision,band).screen("Band ${band+1}",options=options))
            }
            is DspTask.EqDetail->{
                val band=task.band
                if(!DspEq.editable(sound,band)) return TaskResult.Error("Band feedback unavailable")
                val frequencies=DspEq.frequencies(sound,band)
                return when(DspTask.EqDetail.setting(index,frequencies.isNotEmpty())) {
                    DspTask.EqDetail.Setting.FREQUENCY->TaskResult.Open(DspTask.EqFrequency(task.revision,band,frequencies)
                        .screen("Center frequency",options=frequencies.map { "$it Hz" },selected=frequencies.indexOf(sound.frequencies[band])))
                    DspTask.EqDetail.Setting.Q->TaskResult.Open(DspTask.EqQ(task.revision,band).screen("Q","0.7–8.0 · steps of 0.1",value=(sound.q[band]!!/10.0).toString(),numeric=true))
                    null->TaskResult.Error("Select a setting")
                }
            }
            is DspTask.EqFrequency->{
                val frequency=task.frequencies.getOrNull(index) ?: return TaskResult.Error("Select a frequency")
                if(!hardware.audio(15,task.band,frequency)) return TaskResult.Error("Band frequency unavailable")
            }
            is DspTask.EqQ->{
                val q=DspEq.q(value) ?: return TaskResult.Error("Enter 0.7–8.0 in steps of 0.1")
                if(!hardware.audio(16,task.band,q)) return TaskResult.Error("Band Q unavailable")
            }
            is DspTask.EqSaveSlot->{
                val slot=task.slots.getOrNull(index) ?: return TaskResult.Error("Select a preset")
                if(slot !in DspEq.saveSlots(sound)) return TaskResult.Error("EQ save unavailable; edit a factory preset first")
                return TaskResult.Open(DspTask.EqSave(hardware.dspRevision,slot).screen("Save EQ",
                    "Replace ${DspEq.slotName(slot)} with the current frequency, gain and Q values? This also selects it.",options=listOf("Save EQ"),confirm=true))
            }
            is DspTask.EqSave->{
                if(!hardware.audio(73,task.slot)) return TaskResult.Error("Saved preset unavailable")
                context.toast("EQ save requested")
            }
            is DspTask.EqReset->{ if(!hardware.audio(24,1)) return TaskResult.Error("EQ reset unavailable"); context.toast("EQ reset requested") }
            is DspTask.FilterType->{
                val type=DspTask.FilterType.type(index) ?: return TaskResult.Error("Select a type")
                if(!hardware.audio(56,task.face,type)) return TaskResult.Error("Filter state changed; select the setting again")
                context.toast("Filter type requested")
            }
            is DspTask.Reset->{
                if(!hardware.audio(24,task.kind)) return TaskResult.Error("DSP state changed; select the setting again")
                context.toast("Audio defaults requested")
            }
        }
        return TaskResult.Done()
    }
}
