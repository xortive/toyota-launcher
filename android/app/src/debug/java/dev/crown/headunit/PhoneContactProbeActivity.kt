package dev.crown.headunit

import android.app.Activity
import android.os.Bundle
import dev.crown.headunit.media.*
import java.io.File
import org.json.JSONObject

/** Emulator-only fixture identities and redacted state report; never touches a native phone. */
class PhoneContactProbeActivity:Activity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState); check(EmulatorPreview.enabled)
        val media=MediaRepository.get(this)
        fun phone(address:String) {
            media.previewBluetoothFeedback(9,intArrayOf(0))
            media.previewBluetoothFeedback(6,strings=arrayOf(address))
            media.previewBluetoothFeedback(9,intArrayOf(2))
        }
        when(intent.getStringExtra("stage")) {
            "power-on" -> { media.previewPowerFeedback(true); media.previewScenario(EmulatorMedia.Scenario.BLUETOOTH); media.previewBluetoothFeedback(31,intArrayOf(1)) }
            "power-unknown" -> { media.previewScenario(EmulatorMedia.Scenario.BLUETOOTH); media.previewBluetoothFeedback(31,intArrayOf(-1)) }
            "power-call" -> { media.previewScenario(EmulatorMedia.Scenario.CALL); media.previewBluetoothFeedback(31,intArrayOf(1)); media.freezePreviewUpdates(true) }
            "power-projection" -> { media.previewScenario(EmulatorMedia.Scenario.CARPLAY); media.previewBluetoothFeedback(31,intArrayOf(1)) }
            "power-no-echo" -> media.previewPowerFeedback(false)
            "reset" -> { media.forget(A); media.forget(B); phone(A) }
            "phone-a" -> phone(A)
            "phone-b" -> phone(B)
            "duplicate-status" -> media.previewBluetoothFeedback(9,intArrayOf(2))
            "pending-sync-switch" -> {
                phone(A); check(media.contactSyncPolicy(A,ContactSyncPolicy.EACH_CONNECTION)); check(media.syncing); phone(B)
            }
            "report" -> Unit
            "cleanup" -> { media.forget(A); media.forget(B); media.previewPowerFeedback(true); media.freezePreviewUpdates(false); media.previewScenario(EmulatorMedia.Scenario.BLUETOOTH) }
            else -> error("Unknown fixture")
        }
        val a=media.contactBook(A); val b=media.contactBook(B)
        File(filesDir,"phone-contact-probe.json").writeText(JSONObject()
            .put("scope","Synthetic phone identities and contact state only")
            .put("phoneAFavorites",a.favorites.size).put("phoneBFavorites",b.favorites.size)
            .put("phoneASlot1",a.speedDial[1]?.number=="5550102040")
            .put("phoneBSlots",b.speedDial.size).put("phoneAPolicy",a.syncPolicy.name)
            .put("currentPhoneA",media.bluetooth.address==A).put("currentPhoneB",media.bluetooth.address==B)
            .put("syncing",media.syncing).put("syncCompleted",media.bluetooth.syncMessage=="Contacts synced")
            .put("callActive",media.bluetooth.phone.active)
            .put("staleDialRejected",!media.dialForPhone(if(media.bluetooth.address==A)B else A,"5550102040"))
            .put("staleEditRejected",!media.toggleFavorite(if(media.bluetooth.address==A)B else A,Contact("Synthetic","5550102040")))
            .toString(2))
        setContentView(android.widget.TextView(this).apply { text="Synthetic contact probe complete" })
        android.os.Handler(mainLooper).postDelayed({ finish() },500)
    }
    companion object {
        private const val A="02:00:00:09:01:01"
        private const val B="02:00:00:09:01:02"
    }
}
