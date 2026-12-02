package dev.crown.headunit

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.View
import dev.crown.headunit.media.*
import dev.crown.headunit.ui.*
import java.io.File

/** Synthetic callback/page test. No native Bluetooth, audio or phone commands. */
class BluetoothMediaProbeActivity:Activity(),PageHost {
    private var page:MediaPages?=null
    private lateinit var media:MediaRepository
    private lateinit var probeSurface:CrownSurface
    private lateinit var probeFonts:CrownFonts
    override val activity:Activity get()=this
    override val surface get()=probeSurface
    override val fonts get()=probeFonts
    override val vehicle=dev.crown.headunit.data.MockVehicleSource {}
    override val vehicleState=dev.crown.headunit.model.VehicleState.demo()
    override val liveVehicle=false
    override fun useLiveVehicle(enabled:Boolean) {}
    override fun navigate(page:dev.crown.headunit.navigation.Page,tab:Boolean) {}
    override fun back() {}
    override fun open(screen:ActionScreen) {}
    override fun updateTitle() {}
    override fun showing(page:CrownPage)=page===this.page
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        check(EmulatorPreview.enabled)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        media=MediaRepository.get(this); media.freezePreviewUpdates(true)
        media.previewScenario(EmulatorMedia.Scenario.BLUETOOTH)
        applyFixture(intent.getStringExtra("stage") ?: "rich")
        probeSurface=CrownSurface(this,hasHeader=true); probeFonts=CrownFonts(this)
        page=MediaPages(this,dev.crown.headunit.navigation.Page.BT_MUSIC).also { it.build(); it.attach() }
        setContentView(surface)
    }
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent); applyFixture(intent.getStringExtra("stage") ?: "rich") }
    private fun applyFixture(stage:String) {
        fun feedback(code:Int,value:Int)=media.previewBluetoothFeedback(code,intArrayOf(value))
        fun text(code:Int,value:String)=media.previewBluetoothFeedback(code,strings=arrayOf(value))
        val cover=File(filesDir,"synthetic-bt-cover.png")
        when(stage) {
            "rich","samepath" -> {
                text(0,"Synthetic track"); text(1,"Synthetic artist"); text(26,"Synthetic album")
                feedback(2,245000); feedback(28,83000); feedback(47,7); feedback(43,1)
                val bitmap=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(if(stage=="samepath")Color.BLUE else Color.RED)
                cover.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }; bitmap.recycle()
                text(51,cover.absolutePath)
            }
            "track" -> text(0,"Next synthetic track")
            "invalid" -> { feedback(2,0); feedback(28,-1); feedback(43,0); text(51,"https://example.invalid/cover.png") }
            "oversize" -> {
                val large=File(filesDir,"synthetic-oversize-cover.png")
                java.io.RandomAccessFile(large,"rw").use { it.setLength(4_194_305) }
                text(51,large.absolutePath)
            }
            "unknowncodec" -> feedback(47,9)
            "disconnected" -> { feedback(9,0); text(0,"Late synthetic track"); text(51,cover.absolutePath) }
            else -> error("Unknown fixture")
        }
    }
    override fun onDestroy() { page?.close(); if(::media.isInitialized)media.freezePreviewUpdates(false); super.onDestroy() }
}
