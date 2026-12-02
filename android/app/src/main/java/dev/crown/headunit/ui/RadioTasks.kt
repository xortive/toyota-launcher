package dev.crown.headunit.ui

import android.content.Context
import dev.crown.headunit.media.AudioSource
import dev.crown.headunit.media.MediaRepository
import dev.crown.headunit.media.RadioScanOrder

/** Radio action screens opened from the Radio and Radio settings pages. */
sealed class RadioTask(override val action:String):Task {
    /** Band list: FM1–FM3, then AM1–AM2 when the tuner reports an AM range. */
    data object Band:RadioTask("radio-band") {
        fun options(am:Boolean)=listOf("FM1","FM2","FM3")+if(am) listOf("AM1","AM2") else emptyList()
        /** FYT band value for option [index]: 65536 plus the FM bank, or the AM bank. */
        fun value(index:Int):Int?=when(index) { in 0..2->65536+index; in 3..4->index-3; else->null }
    }
    data object Autostore:RadioTask("radio-autostore")
    data object Tune:RadioTask("radio-tune")
    /** Region list; option positions are the FYT region numbers. */
    data object Region:RadioTask("radio-region") {
        val names=listOf("USA","Latin America","Europe / China","OIRT","Japan")
    }
    data class RegionConfirm(val region:Int):RadioTask("radio-region-confirm") {
        override val args get()=listOf(region.toString())
    }
    /** Increase or decrease the AM or FM seek sensitivity. */
    data class Sensitivity(val fm:Boolean):RadioTask("radio-sensitivity") {
        override val args get()=listOf(if(fm) "1" else "0")
        val options get()=listOf("Increase","Decrease")
        /** FYT step for option [index]: −1 raises sensitivity, −2 lowers it. */
        fun step(index:Int):Int?=when(index) { 0->-1; 1->-2; else->null }
    }
    /** Programme types; option positions are the RDS programme type numbers. */
    data object Programme:RadioTask("radio-programme")
    data object ScanOrder:RadioTask("radio-scan-order") {
        val orders=listOf(RadioScanOrder.STRENGTH,RadioScanOrder.FREQUENCY)
        val options=listOf("Strongest signal","Frequency")
    }
    companion object {
        fun decode(action:String,args:List<String>):RadioTask?=when(action) {
            Band.action->Band
            Autostore.action->Autostore
            Tune.action->Tune
            Region.action->Region
            "radio-region-confirm"->args.ints()?.singleOrNull()?.let(::RegionConfirm)
            "radio-sensitivity"->when(args.singleOrNull()) { "0"->Sensitivity(false); "1"->Sensitivity(true); else->null }
            Programme.action->Programme
            ScanOrder.action->ScanOrder
            else->null
        }
    }
}

class RadioTasks(context:Context):TaskHandler {
    private val media=MediaRepository.get(context)
    override fun submit(screen:ActionScreen,index:Int,value:String):TaskResult? {
        val task=RadioTask.decode(screen.action,screen.args) ?: return null
        if(media.policy.calling) return TaskResult.Error("Finish the call before changing this setting")
        when(task) {
            RadioTask.Band->{
                val band=RadioTask.Band.value(index) ?: return TaskResult.Error("Select a band")
                if(media.select(AudioSource.RADIO)) media.radioCommand(11,band)
            }
            RadioTask.Autostore->{ media.select(AudioSource.RADIO); media.radioCommand(10) }
            RadioTask.Tune->{
                val frequency=media.radio.directFrequency(value) ?: return TaskResult.Error("Enter a frequency within the band and channel spacing")
                media.select(AudioSource.RADIO); media.radioCommand(13,3,frequency)
            }
            RadioTask.Region->return TaskResult.Open(RadioTask.RegionConfirm(index).screen("Change radio region","Tuning ranges and spacing will change.",options=listOf("Change"),confirm=true))
            is RadioTask.RegionConfirm->media.radioCommand(12,task.region)
            is RadioTask.Sensitivity->media.radioCommand(14,if(task.fm) 1 else 0,task.step(index) ?: return TaskResult.Error("Select a setting"))
            RadioTask.Programme->media.radioCommand(21,index)
            RadioTask.ScanOrder->media.radioScanOrder(RadioTask.ScanOrder.orders.getOrNull(index) ?: return TaskResult.Error("Select a setting"))
        }
        return TaskResult.Done()
    }
}
