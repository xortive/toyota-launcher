package dev.crown.headunit.data

import android.content.Context
import dev.crown.headunit.media.MediaRepository
import dev.crown.headunit.model.*

/** Popup facade over the shared Bluetooth connection; closing a popup never closes Bluetooth. */
class FytPhoneSource(context:Context,private val changed:(PhoneState)->Unit) {
    private val media=MediaRepository.get(context)
    private var running=false
    fun start() { if(!running) { running=true; media.acquirePopup(); media.observePhone(changed) } }
    fun act(action:PhoneAction)=media.phoneAction(action)
    fun close() { if(running) { running=false; media.unobservePhone(changed); media.releasePopup() } }
}
