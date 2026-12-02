package dev.crown.headunit.ui

import android.content.Context
import dev.crown.headunit.media.Contact
import dev.crown.headunit.media.ContactSyncPolicy
import dev.crown.headunit.media.MediaRepository

/** Bluetooth phone action screens opened from the phone pages and Phone link. */
sealed class PhoneTask(override val action:String):Task {
    /** Connect, disconnect, register or delete the phone at [address]. */
    data class Device(val address:String,val connected:Boolean):PhoneTask("phone-device") {
        override val args get()=listOf(address,connected.toString())
        companion object {
            fun options(paired:Boolean,connected:Boolean)=if(paired) listOf(if(connected) "Disconnect" else "Connect","Delete") else listOf("Register")
            /** Option 1 of a paired phone deletes it; option 0 always connects or disconnects. */
            const val DELETE=1
        }
    }
    data class Delete(val address:String):PhoneTask("phone-delete") {
        override val args get()=listOf(address)
    }
    /** Call [number] with the phone at [owner]. */
    data class Dial(val number:String,val owner:String):PhoneTask("phone-dial") {
        override val args get()=listOf(number,owner)
        fun screen()=screen("Call",number,options=listOf("Call"),confirm=true)
    }
    /** Call, favorite or assign a speed-dial slot for one contact of the phone at [owner]. */
    data class ContactEntry(val owner:String,val name:String,val number:String):PhoneTask("phone-contact") {
        override val args get()=listOf(owner,name,number)
        enum class Choice { CALL, FAVORITE, SPEED_DIAL }
        companion object {
            fun options(favorite:Boolean)=listOf("Call",if(favorite) "Remove favorite" else "Add favorite","Assign speed dial")
            fun choice(index:Int)=Choice.entries.getOrNull(index)
        }
    }
    /** Store a contact in speed-dial slot index+1. */
    data class SpeedAssign(val owner:String,val name:String,val number:String):PhoneTask("phone-speed-assign") {
        override val args get()=listOf(owner,name,number)
        companion object { fun slot(index:Int)=(index+1).takeIf { it in 1..9 } }
    }
    /** Call or clear speed-dial [slot], which held [number] when the screen opened. */
    data class SpeedContact(val owner:String,val slot:Int,val number:String):PhoneTask("phone-speed-contact") {
        override val args get()=listOf(owner,slot.toString(),number)
        companion object { val options=listOf("Call","Clear slot"); const val CLEAR=1 }
    }
    data class SyncPolicy(val owner:String):PhoneTask("phone-contact-sync-policy") {
        override val args get()=listOf(owner)
    }
    /** Turn Bluetooth on or off; [revision] is the power revision the screen was opened at. */
    data class Power(val on:Boolean,val revision:Long):PhoneTask("phone-power") {
        override val args get()=listOf(if(on) "1" else "0",revision.toString())
    }
    data object Name:PhoneTask("phone-name")
    data object Pin:PhoneTask("phone-pin")
    /** Microphone gain; option positions are the FYT gain values. */
    data object Microphone:PhoneTask("phone-microphone") { val options=listOf("Normal","High") }
    data object Ring:PhoneTask("phone-ring")
    /** Whether the USB phone is the connected Bluetooth phone. */
    data object Associate:PhoneTask("phone-associate") {
        val options=listOf("Same phone","Different phone")
        fun same(index:Int)=index==0
    }
    /** Screens that change the phone connection and must wait for a call to end. */
    val blockedDuringCall get()=this is Device || this is Delete || this is Associate || this is Dial
    companion object {
        fun decode(action:String,args:List<String>):PhoneTask?=when(action) {
            "phone-device"->if(args.size==2) Device(args[0],args[1].toBoolean()) else null
            "phone-delete"->args.singleOrNull()?.let(::Delete)
            "phone-dial"->if(args.size==2) Dial(args[0],args[1]) else null
            "phone-contact"->if(args.size==3) ContactEntry(args[0],args[1],args[2]) else null
            "phone-speed-assign"->if(args.size==3) SpeedAssign(args[0],args[1],args[2]) else null
            "phone-speed-contact"->args.getOrNull(1)?.toIntOrNull()?.let { slot -> if(args.size==3) SpeedContact(args[0],slot,args[2]) else null }
            "phone-contact-sync-policy"->args.singleOrNull()?.let(::SyncPolicy)
            "phone-power"->if(args.size==2) Power(args[0]=="1",args[1].toLongOrNull() ?: -1) else null
            Name.action->Name
            Pin.action->Pin
            Microphone.action->Microphone
            Ring.action->Ring
            Associate.action->Associate
            else->null
        }
    }
}

/** Runs phone tasks; [chooseProjection] starts phone projection once the screens have closed. */
class PhoneTasks(context:Context,private val chooseProjection:(sameAsBluetooth:Boolean)->Unit):TaskHandler {
    private val media=MediaRepository.get(context)
    private val reconnect=TaskResult.Error("Reconnect the selected phone and finish the current call")
    override fun submit(screen:ActionScreen,index:Int,value:String):TaskResult? {
        val task=PhoneTask.decode(screen.action,screen.args) ?: return null
        if(media.policy.calling && task.blockedDuringCall) return TaskResult.Error("Finish the call before changing this setting")
        when(task) {
            is PhoneTask.Device->{
                if(index==PhoneTask.Device.DELETE) return TaskResult.Open(PhoneTask.Delete(task.address).screen("Delete phone",screen.title,options=listOf("Delete"),confirm=true))
                if(media.bluetooth.address==task.address && media.bluetooth.linked) media.btCommand(13,1) else media.btText(24,task.address)
            }
            is PhoneTask.Delete->media.forget(task.address)
            is PhoneTask.Dial->if(!media.dialForPhone(task.owner,task.number)) return reconnect
            is PhoneTask.ContactEntry->{
                if(media.bluetooth.address!=task.owner || !media.bluetooth.linked || media.policy.calling) return reconnect
                when(PhoneTask.ContactEntry.choice(index)) {
                    PhoneTask.ContactEntry.Choice.CALL->return TaskResult.Open(PhoneTask.Dial(task.number,task.owner).screen())
                    PhoneTask.ContactEntry.Choice.FAVORITE->if(!media.toggleFavorite(task.owner,Contact(task.name,task.number))) return TaskResult.Error("Cannot save favorite (maximum 100)")
                    PhoneTask.ContactEntry.Choice.SPEED_DIAL->{
                        val slots=media.contactBook(task.owner).speedDial
                        return TaskResult.Open(PhoneTask.SpeedAssign(task.owner,task.name,task.number).screen("Speed dial",task.name,
                            options=(1..9).map { "$it: ${slots[it]?.name?.ifBlank { slots[it]!!.number } ?: "Empty"}" }))
                    }
                    null->Unit
                }
            }
            is PhoneTask.SpeedAssign->{
                val slot=PhoneTask.SpeedAssign.slot(index) ?: return reconnect
                if(!media.assignSpeedDial(task.owner,slot,Contact(task.name,task.number))) return reconnect
            }
            is PhoneTask.SpeedContact->{
                val contact=media.contactBook(task.owner).speedDial[task.slot]
                if(contact==null || contact.number!=task.number) return TaskResult.Error("Speed dial changed; select it again")
                if(index!=PhoneTask.SpeedContact.CLEAR) return TaskResult.Open(PhoneTask.Dial(contact.number,task.owner).screen())
                if(!media.assignSpeedDial(task.owner,task.slot,null)) return reconnect
            }
            is PhoneTask.SyncPolicy->if(!media.contactSyncPolicy(task.owner,ContactSyncPolicy.entries.getOrNull(index) ?: return TaskResult.Error("Select a sync policy"))) return reconnect
            is PhoneTask.Power->if(!media.changeBluetoothPower(task.on,task.revision)) return TaskResult.Error("Power state changed or Bluetooth is in use; select it again")
            PhoneTask.Name->{ if(value.isBlank() || value.length>64) return TaskResult.Error("Enter a name of 1–64 characters"); media.btText(19,value) }
            PhoneTask.Pin->{ if(!value.matches(Regex("[0-9]{4,16}"))) return TaskResult.Error("Enter 4–16 digits"); media.btText(18,value) }
            PhoneTask.Microphone->media.btText(23,index.toString())
            PhoneTask.Ring->{ val n=value.toIntOrNull(); if(n==null || n !in 0..10) return TaskResult.Error("Enter a whole number from 0 to 10"); media.btCommand(30,n) }
            PhoneTask.Associate->{ val same=PhoneTask.Associate.same(index); return TaskResult.Done { chooseProjection(same) } }
        }
        return TaskResult.Done()
    }
}
